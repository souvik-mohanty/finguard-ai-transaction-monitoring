package com.finguard.investigation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finguard.monitoring.Outbox;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class CaseStore {
    // Carry the case identifier and lease token through worker stages.
    record Job(UUID id, UUID transactionId, UUID lease, int attempts) {}
    private final JdbcTemplate db;
    private final Outbox outbox;
    private final ObjectMapper json;

    CaseStore(JdbcTemplate db, Outbox outbox, ObjectMapper json) {
        this.db = db;
        this.outbox = outbox;
        this.json = json;
    }

    @Transactional
    public UUID create(UUID transaction) {
        if (!Boolean.TRUE.equals(db.queryForObject(
                "select exists(select 1 from anomaly_results where transaction_id=?)", Boolean.class, transaction))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Transaction must be scored first");
        }
        UUID id = UUID.randomUUID();
        int inserted = db.update("""
            insert into investigations(id,transaction_id,status) values(?,?,'CREATED')
            on conflict(transaction_id) do nothing
            """, id, transaction);
        if (inserted == 0) {
            return db.queryForObject("select id from investigations where transaction_id=?", UUID.class, transaction);
        }
        history(id, null, "CREATED", null);
        outbox.add("investigation-requested", id);
        return id;
    }

    @Transactional
    public Optional<Job> claim() {
        UUID lease = UUID.randomUUID();
        var jobs = db.query("""
            with candidate as (
              select id from investigations where available_at<=now()
                and status in ('CREATED','EVIDENCE_GATHERING','INVESTIGATING','VERIFYING','NEEDS_REVISION','EVIDENCE_REQUESTED')
              order by available_at,id limit 1 for update skip locked
            )
            update investigations i set status='EVIDENCE_GATHERING',lease=?,
              available_at=now()+interval '15 minutes', attempts=attempts+1,updated_at=now()
            from candidate where i.id=candidate.id returning i.id,i.transaction_id,i.attempts
            """, (rs,n)->new Job(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),lease,rs.getInt(3)), lease);
        jobs.forEach(job -> history(job.id(), null, "EVIDENCE_GATHERING", null));
        return jobs.stream().findFirst();
    }

    @Transactional
    public void stage(Job job, String state, String note) {
        // Only the worker holding the current lease may change a claimed job.
        requireLease(db.update("update investigations set status=?,updated_at=now() where id=? and lease=?",
            state, job.id(), job.lease()));
        history(job.id(), null, state, note);
    }

    @Transactional
    public void complete(Job job, String status, Object report) {
        requireLease(db.update("""
            update investigations set status=?,report=cast(? as jsonb),lease=null,updated_at=now() where id=? and lease=?
            """, status, json.valueToTree(report).toString(), job.id(), job.lease()));
        history(job.id(), null, status, null);
        outbox.add("investigation-completed", job.id());
    }

    @Transactional
    public void fail(Job job) {
        String state = job.attempts() >= 3 ? "MANUAL_REVIEW" : "CREATED";
        if (db.update("""
            update investigations set status=?,lease=null,available_at=now()+interval '15 seconds',updated_at=now()
            where id=? and lease=?
            """, state, job.id(), job.lease()) == 0) return;
        history(job.id(), null, state, "Investigation processing failed");
        outbox.add("investigation-failed", job.id());
    }

    @Transactional
    public void decide(UUID id, UUID actor, String decision, String note) {
        int updated = db.update("""
            update investigations set status=?,updated_at=now(),available_at=now(),
              attempts=case when ?='EVIDENCE_REQUESTED' then 0 else attempts end
            where id=? and status in ('PENDING_REVIEW','MANUAL_REVIEW')
            """, decision, decision, id);
        if (updated == 0) {
            get(id);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Investigation is not awaiting decision");
        }
        history(id, actor, decision, note);
    }

    @Transactional
    public void verifyAgain(UUID id, UUID actor) {
        decide(id, actor, "EVIDENCE_REQUESTED", "Verification requested");
    }

    private void requireLease(int rows) {
        if (rows != 1) throw new IllegalStateException("Investigation lease expired");
    }

    private void history(UUID id, UUID actor, String status, String note) {
        db.update("insert into investigation_history(investigation_id,actor,status,note) values (?,?,?,?)",
            id, actor, status, note);
    }

    Map<String,Object> get(UUID id) {
        return db.queryForList("""
            select i.*,a.score,a.risk,a.model_version from investigations i
            join anomaly_results a on a.transaction_id=i.transaction_id where i.id=?
            """,id).stream().findFirst().orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Investigation not found"));
    }

    Object list(boolean pending, int page) {
        if (page < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page");
        String filter = pending ? "where i.status in ('PENDING_REVIEW','MANUAL_REVIEW')" : "";
        return db.queryForList("""
            select i.id,i.transaction_id,i.status,i.updated_at,a.score,a.risk
            from investigations i join anomaly_results a on a.transaction_id=i.transaction_id
            """ + filter + " order by i.updated_at desc,i.id limit 50 offset ?", 50L*page);
    }

    Object history(UUID id) {
        get(id);
        return db.queryForList("""
            select actor,status,note,created_at from investigation_history where investigation_id=? order by id
            """,id);
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Persists investigation state, reports and review
// history.
//
// How the file fits into FinGuard
// Transactional SQL creates one case per scored
// transaction, claims due jobs with skip-locked rows and
// lease tokens, and commits state changes alongside
// history and any resulting outbox event.
//
// Why the boundary exists
// Investigations need persistent state, restart-safe job
// ownership and audit history.
//
// Execution and data flow
// The store creates unique cases, claims work with
// database locking and records status transitions and
// audit history. A lease token fences stale workers and
// faults lead to bounded retries before manual review.
//
// Design reasoning and trade-offs
// Claim, stage and decision updates have short
// transactional boundaries. Slow chat and retrieval
// calls belong outside those boundaries so they do not
// hold row locks across network requests.
//
// First place to read
// Carry the case identifier and lease token through
// worker stages.
//
// Second place to read
// Only the worker holding the current lease may change a
// claimed job.
//
// Trace the caller and dependencies
// Follow the constructor dependencies to locate the
// boundary between this class and Spring-managed
// collaborators.
//
// Check the contract before editing
// Compare the Java type or method contract with its
// callers, the relevant SQL schema, and the tests before
// changing it.
//
// Verify the behavior
// For a service change, verify both the successful path
// and the first boundary where invalid input, a missing
// record, or an infrastructure failure stops processing.
//
// Before extending the implementation
// Use an existing caller or test as a concrete example.
// Track where each value changes representation, where
// errors surface, and which component owns the resulting
// state.
//


// What this does: Persists investigation state, reports and review history.
// How it works: Transactional SQL creates one case per scored transaction, claims due jobs with skip-locked rows and lease tokens, and commits state changes alongside history and any resulting outbox event.

// Why this file is needed: Investigations need persistent state, restart-safe job ownership and audit history.

// Beginner explanation: This class saves where a case is in the process. It lets a worker claim a case and records each allowed change to its status.
