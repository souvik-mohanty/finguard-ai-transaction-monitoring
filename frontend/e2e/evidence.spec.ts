import { expect, test } from '@playwright/test'
import { randomUUID } from 'node:crypto'

function examplePdf() {
  const streams = [
    'BT /F1 14 Tf 40 720 Td (Transaction oversight handbook) Tj ET',
    'BT /F1 14 Tf 40 720 Td (Escalate connected beneficiary transfers to an authorized auditor.) Tj ET',
  ]
  const objects = [
    '<< /Type /Catalog /Pages 2 0 R >>',
    '<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 5 0 R >> >> /Contents 6 0 R >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 5 0 R >> >> /Contents 7 0 R >>',
    '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>',
    ...streams.map(stream => '<< /Length ' + stream.length + ' >>\nstream\n' + stream + '\nendstream'),
  ]
  let body = '%PDF-1.4\n'
  const offsets = objects.map((object, index) => {
    const offset = body.length
    body += (index + 1) + ' 0 obj\n' + object + '\nendobj\n'
    return offset.toString().padStart(10, '0') + ' 00000 n \n'
  })
  return Buffer.from(body + 'xref\n0 ' + (objects.length + 1) + '\n0000000000 65535 f \n'
    + offsets.join('') + 'trailer\n<< /Size ' + (objects.length + 1)
    + ' /Root 1 0 R >>\nstartxref\n' + body.length + '\n%%EOF\n')
}

// Exercise upload and retrieval through public API behavior.
test('indexes a two-page PDF and returns page-aware evidence in each retrieval mode', async ({request}) => {
  const email = process.env.ADMIN_EMAIL ?? 'admin@example.test'
  const password = process.env.ADMIN_PASSWORD
  if (!password) throw new Error('Set ADMIN_PASSWORD to the running stack bootstrap password')
  let token = ''
  await expect.poll(async () => {
    const login = await request.post('/api/v1/auth/login',{data:{email,password}})
    if (login.ok()) token = (await login.json()).accessToken
    return login.status()
  },{timeout:15000}).toBe(200)
  const headers = {Authorization:'Bearer ' + token}
  const scope = randomUUID()
  const title = 'Synthetic beneficiary review handbook'
  const content = examplePdf()
  const upload = await request.post('/api/v1/documents',{headers,multipart:{
    file:{name:'handbook.pdf',mimeType:'application/pdf',buffer:content},
    title,version:scope,scope,effectiveDate:'2025-01-01',
  }})
  expect(upload.ok()).toBeTruthy()
  const id = (await upload.json()).id
  const download = await request.get('/api/v1/documents/' + id + '/pdf',{headers})
  expect(await download.body()).toEqual(content)
  const search = {query:'connected beneficiary transfers',scope,asOf:'2025-01-01'}
  const defaultResponse = await request.post('/api/v1/rag/search',{headers,data:search})
  expect(defaultResponse.ok()).toBeTruthy()
  const defaultPassages = await defaultResponse.json()
  for (const mode of ['keyword','vector','hybrid','rerank']) {
    const response = await request.post('/api/v1/rag/search',{headers,data:{...search,mode}})
    expect(response.ok()).toBeTruthy()
    const passages = await response.json()
    // Verify the page metadata that makes a result usable as a citation.
    expect(passages[0]).toMatchObject({documentId:id,title,pageNumber:2})
    if (mode === 'vector') expect(defaultPassages).toEqual(passages)
  }
  const earlier = await request.post('/api/v1/rag/search',{headers,data:{
    query:'connected beneficiary transfers',mode:'keyword',scope,asOf:'2024-12-31',
  }})
  expect(await earlier.json()).toEqual([])
})

// TECHNICAL OVERVIEW
//
// Responsibility
// Tests PDF upload and page-level policy search across
// retrieval modes.
//
// How the file fits into FinGuard
// It generates a two-page PDF, uploads and downloads it,
// checks the returned citation in each mode and verifies
// that a search date before publication excludes the
// document.
//
// Why the boundary exists
// Policy ingestion and search have to preserve usable
// source citations through the whole stack.
//
// Execution and data flow
// The test builds a multi-page synthetic PDF, uploads
// it, checks download integrity and queries for
// page-level passages in several retrieval modes. It
// also checks effective-date filtering.
//
// Design reasoning and trade-offs
// A relevant-looking passage is not enough if its
// citation is wrong. This test protects source fidelity
// and basic retrieval integration.
//
// First place to read
// Exercise upload and retrieval through public API
// behavior.
//
// Second place to read
// Verify the page metadata that makes a result usable as
// a citation.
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


// What this does: Tests PDF upload and page-level policy search across retrieval modes.
// How it works: It generates a two-page PDF, uploads and downloads it, checks the returned citation in each mode and verifies that a search date before publication excludes the document.

// Why this file is needed: Policy ingestion and search have to preserve usable source citations through the whole stack.

// Beginner explanation: The test uploads a small PDF and checks that search finds the expected passage on the right page.
