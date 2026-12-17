package com.finguard.transaction;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class StatementImport {
    private final JdbcTemplate db;
    private final TransactionRepository transactions;
    private final TransactionService service;
    private final ObjectMapper json;

    StatementImport(JdbcTemplate db, TransactionRepository transactions, TransactionService service, ObjectMapper json) {
        this.db = db;
        this.transactions = transactions;
        this.service = service;
        this.json = json;
    }

    @Transactional
    public StatementController.Result save(UUID ownerId, StatementController.Confirm request) {
        db.update("""
            insert into accounts(id, owner_id, bank_account_number) values (?, ?, ?)
            on conflict (owner_id, bank_account_number) do nothing
            """, UUID.randomUUID(), ownerId, request.bankAccountNumber());
        // Serializing imports to one account makes retry and duplicate counts consistent.
        UUID accountId = db.queryForObject("""
            select id from accounts where owner_id=? and bank_account_number=? for update
            """, UUID.class, ownerId, request.bankAccountNumber());
        var occurrences = new HashMap<String, Integer>();
        var imported = new ArrayList<UUID>();
        for (var row : request.rows()) {
            String canonical = json.valueToTree(List.of(row.date().toString(), row.amount().stripTrailingZeros().toPlainString(),
                row.currency(), row.direction().name(), normalize(row.description()), normalize(row.reference()))).toString();
            String key = fingerprint(canonical + ":" + occurrences.merge(canonical, 1, Integer::sum));
            if (transactions.existsByAccountIdAndStatementKey(accountId, key)) continue;
            var details = new TransactionService.Details(row.amount(), row.currency(),
                row.date().atStartOfDay(ZoneOffset.UTC).toInstant());
            imported.add(service.importStatementRow(accountId, details, row.direction().name(),
                row.description(), row.reference(), key).id());
        }
        return new StatementController.Result(accountId, imported.size(), request.rows().size() - imported.size(), imported);
    }

    private String normalize(String value) {
        return value == null ? "" : value.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private String fingerprint(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}

// Technical overview
// Confirmation locates an account by the authenticated owner ID and the reviewed bank account number.
// A PostgreSQL upsert and row lock coordinate simultaneous imports from the same workspace.
// The row signature includes confirmed posting data and occurrence count to preserve repeated identical rows.
// The transaction service creates each missing row and adds its scoring event to the existing outbox.
// The database commits the batch, account and events atomically.
// Beginner explanation
// Import finds your account by its bank number, skips previously imported copies, and queues fresh rows for scoring.
