import { defineConfig } from '@playwright/test'
// Keep browser test options in one configuration shared by the suite.
export default defineConfig({ testDir:'./e2e', timeout:120000,
  // Point API and browser tests at the selected running application.
  use:{baseURL:process.env.FINGUARD_URL ?? 'http://localhost:5173', trace:'retain-on-failure'} })

// TECHNICAL OVERVIEW
//
// Responsibility
// Configures how the browser integration suite runs.
//
// How the file fits into FinGuard
// It selects the end-to-end test directory, applies a
// timeout and configurable application URL, and retains
// traces for failed tests.
//
// Why the boundary exists
// Browser tests need a common address, time limits and
// debugging options.
//
// Execution and data flow
// Playwright discovers scenarios in the test directory
// and applies shared timeout and browser configuration.
// Tests can change the base URL through an environment
// variable for a different stack.
//
// Design reasoning and trade-offs
// The browser suite verifies behavior across services,
// so health and fixture readiness matter before it
// starts. Artifacts can help diagnose timing and UI
// failures.
//
// First place to read
// Keep browser test options in one configuration shared
// by the suite.
//
// Second place to read
// Point API and browser tests at the selected running
// application.
//
// Trace the caller and dependencies
// Check TypeScript types at the request boundary and
// keep the actual HTTP response contract compatible with
// its consumers.
//
// Check the contract before editing
// Run the frontend build and the appropriate browser
// test when changing URL routing, runtime configuration,
// or shared client behavior.
//
// Verify the behavior
// Browser-visible state can lag background work, so
// tests should verify persisted outcomes rather than
// assume an immediate update.
//
// Before extending the implementation
// Use an existing caller or test as a concrete example.
// Track where each value changes representation, where
// errors surface, and which component owns the resulting
// state.
//


// What this does: Configures how the browser integration suite runs.
// How it works: It selects the end-to-end test directory, applies a timeout and configurable application URL, and retains traces for failed tests.

// Why this file is needed: Browser tests need a common address, time limits and debugging options.

// Beginner explanation: The settings tell Playwright where to open the website, how long to wait and what evidence to save if a test fails.
