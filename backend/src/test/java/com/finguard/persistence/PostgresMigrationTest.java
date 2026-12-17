package com.finguard.persistence;

import java.sql.DriverManager;
import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import static org.assertj.core.api.Assertions.*;

// Run schema checks against a real PostgreSQL deployment when Docker is available.
@Testcontainers(disabledWithoutDocker = true)
class PostgresMigrationTest {
    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @Test
    void appliesMigrationsAndEnforcesTransferConstraints() throws SQLException {
        var flyway = Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(),
            postgres.getPassword()).load();
        // A fresh database must apply every discovered migration before constraints are checked.
        int pendingMigrations = flyway.info().pending().length;
        assertThat(pendingMigrations).isPositive();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(pendingMigrations);
        assertThat(flyway.info().pending()).isEmpty();

        try (var connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement()) {
            try (var extension = statement.executeQuery("select '[1,0]'::vector <=> '[1,0]'::vector")) {
                assertThat(extension.next()).isTrue();
                assertThat(extension.getDouble(1)).isZero();
            }
            statement.executeUpdate("""
                insert into app_users(id,email,password_hash,role)
                values ('00000000-0000-0000-0000-000000000001','test@example.test','test-hash','ADMIN')
                """);
            statement.executeUpdate("""
                insert into accounts(id,owner_id)
                values ('00000000-0000-0000-0000-000000000002','00000000-0000-0000-0000-000000000001')
                """);
            assertThatExceptionOfType(SQLException.class).isThrownBy(() -> statement.executeUpdate("""
                insert into transactions(id,account_id,beneficiary_id,amount,currency,occurred_at,status,version)
                values ('00000000-0000-0000-0000-000000000003','00000000-0000-0000-0000-000000000002',
                  '00000000-0000-0000-0000-000000000002',1000.00,'INR',now(),'RECORDED',0)
                """)).satisfies(error -> assertThat(error.getSQLState()).isEqualTo("23514"));
        }
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Checks that Flyway migrations work in PostgreSQL with
// pgvector.
//
// How the file fits into FinGuard
// Testcontainers starts a pgvector database. The test
// runs Flyway, performs a vector comparison and checks
// that a self-transfer is rejected.
//
// Why the boundary exists
// Schema checks need a real PostgreSQL instance with
// pgvector support.
//
// Execution and data flow
// The test starts a pgvector-enabled PostgreSQL
// container, applies Flyway migrations and checks schema
// behavior. It verifies database features a mock
// repository cannot reproduce.
//
// Design reasoning and trade-offs
// The isolated database prevents tests from touching a
// live Neon schema. A skipped container test is
// different from a passing schema test.
//
// First place to read
// Run schema checks against a real PostgreSQL deployment
// when Docker is available.
//
// Second place to read
// Apply the real migrations before evaluating database
// constraints.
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


// What this does: Checks that Flyway migrations work in PostgreSQL with pgvector.
// How it works: Testcontainers starts a pgvector database. The test runs Flyway, performs a vector comparison and checks that a self-transfer is rejected.

// Why this file is needed: Schema checks need a real PostgreSQL instance with pgvector support.

// Beginner explanation: The test starts a temporary database when Docker is available, runs the migrations and checks that the database enforces its rules.
