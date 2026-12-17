package com.finguard.monitoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class AnomalyService {
    private final JdbcTemplate db;
    private final ModelScorer model;
    private final JobQueue jobs;
    private final ObjectMapper json;
    private final MeterRegistry metrics;

    AnomalyService(JdbcTemplate db, ModelScorer model, JobQueue jobs, ObjectMapper json,
                   MeterRegistry metrics) {
        this.db = db;
        this.model = model;
        this.jobs = jobs;
        this.json = json;
        this.metrics = metrics;
    }

    @Transactional
    public Map<String, Object> score(UUID id) {
        // Lock this transfer while checking its prior score and persisting a new result.
        // Statement rows have a posting date only. Use noon for the model's hour feature
        // and exclude date-only rows from the hourly velocity feature.
        var row = db.queryForList("""
            select t.amount, case when t.statement_direction is not null then 12
                else extract(hour from t.occurred_at at time zone 'UTC') end as hour_utc,
            greatest(0, extract(epoch from t.occurred_at-a.created_at)/86400) as age, t.status,
            case when t.statement_direction is not null then 0 else
              (select count(*) from transactions h where h.account_id=t.account_id and h.status='RECORDED'
                and h.statement_direction is null
                and h.occurred_at >= t.occurred_at-interval '1 hour' and h.occurred_at<t.occurred_at) end as recent,
            coalesce((select avg(h.amount) from transactions h where h.account_id=t.account_id
              and h.currency=t.currency and h.status='RECORDED' and h.occurred_at<t.occurred_at
              and h.occurred_at >= t.occurred_at-interval '90 days'), 4000) as average,
            case when t.beneficiary_id is not null and not exists (
              select 1 from transactions h where h.account_id=t.account_id and h.status='RECORDED'
              and h.beneficiary_id=t.beneficiary_id and h.occurred_at<t.occurred_at) then 1 else 0 end as new_beneficiary,
            case when t.location<>(select h.location from transactions h where h.account_id=t.account_id
              and h.status='RECORDED' and h.location is not null and h.occurred_at<t.occurred_at
              order by h.occurred_at desc,h.id limit 1) then 1 else 0 end as location_change
            from transactions t join accounts a on a.id=t.account_id where t.id=? for update of t
            """, id).stream().findFirst().orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found"));
        var existing = db.queryForList("select * from anomaly_results where transaction_id=?", id);
        if (!existing.isEmpty()) return existing.getFirst();
        if ("VOIDED".equals(row.get("status"))) return Map.of("transaction_id", id, "status", "VOIDED");
        float amount = number(row, "amount");
        float average = number(row, "average");
        // The array order follows the declared training contract, not the SQL column order.
        float[] features = {amount, number(row, "hour_utc"), number(row, "recent"), average,
            amount / average, number(row, "age"), number(row, "new_beneficiary"), number(row, "location_change")};
        double value = model.score(features);
        String risk = model.high(value) ? "HIGH" : "NORMAL";
        var values = new LinkedHashMap<String, Float>();
        for (int i = 0; i < features.length; i++) values.put(ModelScorer.FEATURES.get(i), features[i]);
        db.update("""
            insert into anomaly_results(transaction_id,score,risk,model_version,features)
            values (?,?,?,?,cast(? as jsonb))
            """, id, value, risk, model.version(), json.valueToTree(values).toString());
        if (risk.equals("HIGH")) jobs.add(JobQueue.Type.OPEN_CASE, id);
        metrics.counter("finguard.transactions.scored", "risk", risk).increment();
        return db.queryForMap("select * from anomaly_results where transaction_id=?", id);
    }

    private float number(Map<String, Object> row, String key) {
        return ((Number) row.get(key)).floatValue();
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Calculates and persists the anomaly result for a
// recorded transfer.
//
// How the file fits into FinGuard
// It locks the transaction, checks for an existing
// result, derives the eight features from earlier
// account activity, and records the ONNX score and any
// high-risk jobs event together.
//
// Why the boundary exists
// The scorer needs a stable set of inputs and a single
// persisted result per transaction.
//
// Execution and data flow
// The first query derives event-time features and locks
// the target row. An existing result short-circuits
// replay, while a voided transaction is skipped. ONNX
// receives eight float values; the result stores the
// corresponding named snapshot and model identity.
//
// Design reasoning and trade-offs
// The high-risk event intent is written alongside the
// score in a database transaction. Historical averages
// use matching currency, and strict time cutoffs exclude
// the subject from its own history.
//
// First place to read
// Lock this transfer while checking its prior score and
// persisting a new result.
//
// Second place to read
// The array order follows the declared training
// contract, not the SQL column order.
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


// What this does: Calculates and persists the anomaly result for a recorded transfer.
// How it works: It locks the transaction, checks for an existing result, derives the eight features from earlier account activity, and records the ONNX score and any high-risk investigation job together.

// Why this file is needed: The scorer needs a stable set of inputs and a single persisted result per transaction.

// Beginner explanation: It gathers facts like amount and recent activity, asks the model for a score, saves the result and queues high-risk events.
