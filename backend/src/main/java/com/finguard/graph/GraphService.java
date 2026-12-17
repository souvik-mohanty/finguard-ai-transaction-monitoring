package com.finguard.graph;

import java.util.*;
import java.time.Instant;
import java.sql.Timestamp;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GraphService {
    private final JdbcTemplate db;

    GraphService(JdbcTemplate db) { this.db = db; }

    public UUID accountForTransaction(UUID id) {
        var accounts = db.queryForList("select account_id from transactions where id=?", UUID.class, id);
        if (accounts.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found");
        return accounts.getFirst();
    }

    // The database traversal is bounded before it becomes part of an investigation.
    public List<Map<String, Object>> relationships(UUID id) {
        return relationships(id, null);
    }

    public List<Map<String, Object>> relationships(UUID id, Instant asOf) {
        if (!Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from accounts where id=?)", Boolean.class, id))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found");
        }
        return db.queryForList("""
            with recursive cutoff(at) as (values (coalesce(cast(? as timestamptz), 'infinity'))),
            walk(account_id, via, kind, depth, path) as (
              select cast(? as uuid), null::uuid, null::text, 0, array[cast(? as uuid)]
              union all
              select edge.target, w.account_id, edge.kind, w.depth+1, w.path || edge.target
              from walk w cross join lateral (
                select target, kind from (
                  select destination_id as target, kind from account_relationships where source_id=w.account_id
                    and (recorded_at < (select at from cutoff) or (select at from cutoff)='infinity')
                  union
                  select source_id as target, kind from account_relationships where destination_id=w.account_id
                    and (recorded_at < (select at from cutoff) or (select at from cutoff)='infinity')
                  union
                  select beneficiary_id as target, 'TRANSFER' from transactions
                  where account_id=w.account_id and beneficiary_id is not null and status='RECORDED' and occurred_at < (select at from cutoff)
                  union
                  select account_id as target, 'TRANSFER' from transactions
                  where beneficiary_id=w.account_id and status='RECORDED' and occurred_at < (select at from cutoff)
                ) neighbors where target<>all(w.path) order by target,kind limit 12
              ) edge where w.depth<2
            )
            select distinct account_id, via, kind, depth from walk where depth>0
            order by depth, account_id, via, kind limit 50
            """, asOf == null ? null : Timestamp.from(asOf), id, id);
    }

    public List<Map<String, Object>> connectedTransactions(UUID id) {
        UUID[] related = relationships(id).stream().map(row -> (UUID) row.get("account_id"))
            .distinct().toArray(UUID[]::new);
        return db.queryForList("""
            select t.id,t.account_id,t.amount,t.currency,t.occurred_at,t.status,a.risk
            from transactions t left join anomaly_results a on a.transaction_id=t.id
            where t.account_id=any(?) order by t.occurred_at desc,t.id limit 50
            """, (Object) related);
    }

    // Count relationship activity before the subject transaction's occurrence time.
    public Optional<Map<String, Object>> beneficiaryActivity(UUID transactionId) {
        return db.queryForList("""
            select subject.beneficiary_id, count(h.id) as transfer_count,
                   count(distinct h.account_id) as sender_count,
                   count(h.id) filter (where h.account_id=subject.account_id) as source_transfer_count,
                   count(a.transaction_id) as high_risk_count
            from transactions subject
            left join transactions h on h.beneficiary_id=subject.beneficiary_id
              and h.status='RECORDED' and h.occurred_at >= subject.occurred_at-interval '30 days'
              and h.occurred_at < subject.occurred_at
            left join anomaly_results a on a.transaction_id=h.id and a.risk='HIGH'
            where subject.id=? and subject.beneficiary_id is not null
            group by subject.beneficiary_id,subject.account_id
            """, transactionId).stream().findFirst();
    }

    public void link(UUID source, UUID destination, String kind) {
        if (source.equals(destination)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Accounts must differ");
        db.update("""
            insert into account_relationships(source_id,destination_id,kind) values(?,?,?)
            on conflict do nothing
            """, source, destination, kind);
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Builds account relationship and shared-beneficiary
// evidence.
//
// How the file fits into FinGuard
// A bounded recursive PostgreSQL query combines explicit
// links with transfer edges. Separate queries fetch
// connected transactions and count earlier beneficiary
// activity.
//
// Why the boundary exists
// Investigators need context about shared beneficiaries
// and connected accounts without unbounded searches.
//
// Execution and data flow
// Recursive queries follow a limited set of account
// links. Related transfers and prior beneficiary
// observations provide evidence about repeat transfers
// and shared recipients. The time window excludes the
// subject transfer.
//
// Design reasoning and trade-offs
// Depth and row limits protect query cost and avoid
// returning excessive context. A relationship is an
// investigation clue and does not prove fraud.
//
// First place to read
// The database traversal is bounded before it becomes
// part of an investigation.
//
// Second place to read
// Count relationship activity before the subject
// transaction's occurrence time.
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


// What this does: Builds account relationship and shared-beneficiary evidence.
// How it works: A bounded recursive PostgreSQL query combines explicit links with transfer edges. Separate queries fetch connected transactions and count earlier beneficiary activity.

// Why this file is needed: Investigators need context about shared beneficiaries and connected accounts without unbounded searches.

// Beginner explanation: It follows stored account links only a limited number of steps, then returns connections and transfer activity that could help explain an alert.
