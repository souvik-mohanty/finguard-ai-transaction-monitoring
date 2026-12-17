package com.finguard.monitoring;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class JobWorker {
    private static final Logger log = LoggerFactory.getLogger(JobWorker.class);
    private static final int MAX_FAILURES = 4;
    private static final int BATCH_SIZE = 20;

    private record Job(long id, JobQueue.Type kind, UUID transactionId, UUID lease, int failures) {}

    private final JdbcTemplate db;
    private final TransactionTemplate transactions;
    private final AnomalyService scorer;
    private final Consumer<UUID> scheduleInvestigation;

    JobWorker(JdbcTemplate db, TransactionTemplate transactions, AnomalyService scorer,
              Consumer<UUID> scheduleInvestigation, MeterRegistry metrics) {
        this.db = db;
        this.transactions = transactions;
        this.scorer = scorer;
        this.scheduleInvestigation = scheduleInvestigation;
        for (var type : JobQueue.Type.values()) {
            var tags = List.of(Tag.of("type", type.name()));
            metrics.gauge("finguard.jobs.pending", tags, this, worker -> worker.count(type, false));
            metrics.gauge("finguard.jobs.failed", tags, this, worker -> worker.count(type, true));
        }
    }

    @Scheduled(fixedDelayString = "${finguard.job-delay:1000}", scheduler = "scoringScheduler")
    void poll() {
        for (int i = 0; i < BATCH_SIZE; i++) {
            var job = claim();
            if (job.isEmpty()) return;
            run(job.get());
        }
    }

    private Optional<Job> claim() {
        UUID lease = UUID.randomUUID();
        // One statement commits a recoverable claim and skips work locked by other instances.
        return db.query("""
            with candidate as (
                select id from transaction_jobs
                where completed_at is null and failed_at is null and available_at <= now()
                order by available_at, id limit 1 for update skip locked
            )
            update transaction_jobs j set lease=?, available_at=now()+interval '1 minute'
            from candidate where j.id=candidate.id
            returning j.id, j.kind, j.transaction_id, j.failures
            """, (rs, row) -> new Job(rs.getLong(1), JobQueue.Type.valueOf(rs.getString(2)),
                rs.getObject(3, UUID.class), lease, rs.getInt(4)), lease).stream().findFirst();
    }

    private void run(Job job) {
        try {
            transactions.executeWithoutResult(status -> {
                // Fence expired claims and keep the row locked until both work and completion commit.
                if (db.queryForList("""
                    select id from transaction_jobs where id=? and lease=? for update
                    """, Long.class, job.id(), job.lease()).isEmpty()) return;
                switch (job.kind()) {
                    case SCORE -> scorer.score(job.transactionId());
                    case OPEN_CASE -> scheduleInvestigation.accept(job.transactionId());
                }
                db.update("update transaction_jobs set completed_at=now(), lease=null where id=?", job.id());
            });
        } catch (RuntimeException failure) {
            int failures = job.failures() + 1;
            boolean exhausted = failures >= MAX_FAILURES;
            db.update("""
                update transaction_jobs set lease=null, failures=?, available_at=now()+(? * interval '1 second'),
                    failed_at=case when ? then now() end where id=? and lease=?
                """, failures, 1 << (failures - 1), exhausted, job.id(), job.lease());
            log.warn("Database job {} ({}) failed on attempt {}{}", job.id(), job.kind(), failures,
                exhausted ? " and exhausted retries" : "", failure);
        }
    }

    private long count(JobQueue.Type type, boolean failed) {
        return db.queryForObject("""
            select count(*) from transaction_jobs
            where kind=? and completed_at is null and (failed_at is not null)=?
            """, Long.class, type.name(), failed);
    }
}
