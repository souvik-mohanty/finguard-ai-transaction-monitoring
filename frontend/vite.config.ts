import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwind from '@tailwindcss/vite'

export default defineConfig({
  // Register React and Tailwind before running development or production transforms.
  plugins: [react(), tailwind()],
  // Send browser API requests to the configured backend during local development.
  server: { proxy: { '/api': 'http://localhost:8080' } },
})

// TECHNICAL OVERVIEW
//
// Responsibility
// Configures the frontend build and development API
// routing.
//
// How the file fits into FinGuard
// Vite loads the React and Tailwind plugins and proxies
// development requests under /api to the backend.
//
// Why the boundary exists
// The frontend needs a local build and dev server that
// can reach the backend API.
//
// Execution and data flow
// Vite loads the frontend plugin chain and sets up the
// local proxy. React and Tailwind are transformed as
// part of the build. Development requests can use the
// same API path the production site exposes.
//
// Design reasoning and trade-offs
// This config joins the frontend build and local
// runtime. The built Docker frontend is served by nginx,
// so Vite proxy changes do not alter nginx routing.
//
// First place to read
// Register React and Tailwind before running development
// or production transforms.
//
// Second place to read
// Send browser API requests to the configured backend
// during local development.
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


// What this does: Configures the frontend build and development API routing.
// How it works: Vite loads the React and Tailwind plugins and proxies development requests under /api to the backend.

// Why this file is needed: The frontend needs a local build and dev server that can reach the backend API.

// Beginner explanation: Vite uses these settings to build the React code and forward local API calls to Spring Boot.
