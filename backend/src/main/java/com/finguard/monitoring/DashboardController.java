package com.finguard.monitoring;

import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/dashboard")
class DashboardController {
    private final JdbcTemplate db;
    DashboardController(JdbcTemplate db) { this.db = db; }

    @GetMapping
    // The date series lets the chart include days that have no matching events.
    Object overview() {
        // Let PostgreSQL aggregate the records before returning the dashboard summary.
        return Map.of("totals", db.queryForMap("""
            select (select count(*) from transactions where status='RECORDED') as transactions,
              (select count(*) from anomaly_results where risk='HIGH') as high_risk,
              (select count(*) from investigations where status in ('PENDING_REVIEW','MANUAL_REVIEW')) as pending,
              (select count(*) from investigations where status='APPROVED') as approved
            """), "trend", db.queryForList("""
            select days.day::date::text as day,count(t.id) as count from
              generate_series(current_date-13,current_date,'1 day') days(day)
              left join transactions t on t.occurred_at>=days.day and t.occurred_at<days.day+interval '1 day'
                and t.status='RECORDED'
              group by days.day order by days.day
            """));
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Provides operational counts and daily transaction
// trends for the dashboard.
//
// How the file fits into FinGuard
// SQL queries aggregate recorded transactions, high
// scores and review states, and a date series fills days
// with no recorded activity.
//
// Why the boundary exists
// The overview needs small summaries instead of loading
// all transactions and cases.
//
// Execution and data flow
// The dashboard endpoint calculates aggregate counts and
// recent trend buckets with SQL. The response is sized
// for charting rather than returning raw account
// history.
//
// Design reasoning and trade-offs
// Centralized aggregates give the UI consistent
// definitions. Under heavier read load, check plans,
// date ranges, and query cost before adding a cache.
//
// First place to read
// Let PostgreSQL aggregate the records before returning
// the dashboard summary.
//
// Second place to read
// The date series lets the chart include days that have
// no matching events.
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


// What this does: Provides operational counts and daily transaction trends for the dashboard.
// How it works: SQL queries aggregate recorded transactions, high scores and review states, and a date series fills days with no recorded activity.

// Why this file is needed: The overview needs small summaries instead of loading all transactions and cases.

// Beginner explanation: This controller asks the database to count and group records, then sends the resulting totals to the dashboard.
