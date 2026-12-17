package com.finguard.monitoring;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class JobQueue {
    public enum Type { SCORE, OPEN_CASE }

    private final JdbcTemplate db;

    JobQueue(JdbcTemplate db) {
        this.db = db;
    }

    // The caller's transaction commits the domain change and its job together.
    public void add(Type type, UUID transactionId) {
        db.update("""
            insert into transaction_jobs(kind, transaction_id) values (?, ?)
            on conflict (kind, transaction_id) do nothing
            """, type.name(), transactionId);
    }
}
