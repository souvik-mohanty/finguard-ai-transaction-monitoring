import { expect, test } from '@playwright/test'
import { randomInt } from 'node:crypto'

// Exercise the deployed application through a browser session.
test('platform admin records a suspicious transaction and reviews the case', async ({page,request}) => {
  const email = process.env.ADMIN_EMAIL ?? 'admin@example.test'
  const password = process.env.ADMIN_PASSWORD
  if (!password) throw new Error('Set ADMIN_PASSWORD to the running stack bootstrap password')
  const api = '/api/v1'
  let accessToken = ''
  // Scoring and investigation are asynchronous, so poll for a bounded expected outcome.
  await expect.poll(async () => {
    const login = await request.post(api + '/auth/login',{data:{email,password}})
    if (login.ok()) accessToken = (await login.json()).accessToken
    return login.status()
  },{timeout:15000}).toBe(200)
  const headers = {Authorization:'Bearer ' + accessToken}
  expect((await request.post(api + '/documents/demo',{headers})).ok()).toBeTruthy()

  const profile = await request.get(api + '/auth/me',{headers})
  const ownerId = (await profile.json()).id
  const bankNumber = () => '000' + randomInt(100000000, 1000000000)
  const accountResponse = await request.post(api + '/accounts',{headers,data:{ownerId,bankAccountNumber:bankNumber()}})
  const beneficiaryId = (await accountResponse.json()).id
  const normal = await request.post(api + '/transactions',{headers,data:{accountId:beneficiaryId,
    transaction:{amount:4000,currency:'INR',occurredAt:'2025-01-01T12:00:00Z'}}})
  const normalId = (await normal.json()).id
  await expect.poll(async () => {
    const result = await request.get(api + '/transactions/' + normalId + '/anomaly',{headers})
    return result.ok() ? (await result.json()).risk : undefined
  },{timeout:25000}).toBe('NORMAL')

  await page.goto('/transactions')
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button',{name:'Sign in'}).click()
  await page.getByRole('button',{name:'Record transaction'}).click()
  await page.getByLabel('Bank account number',{exact:true}).fill(bankNumber())
  await page.getByRole('button',{name:'Create account'}).click()
  const account = page.getByRole('combobox',{name:'Bank account',exact:true}).first()
  await expect(account).toHaveValue(/^[0-9a-f-]{36}$/)
  const accountId = await account.inputValue()
  const otherAccount = await request.post(api + '/accounts',{headers,data:{ownerId,bankAccountNumber:bankNumber()}})
  for (const sender of [accountId,(await otherAccount.json()).id]) {
    const history = await request.post(api + '/transactions',{headers,data:{accountId:sender,
      transaction:{amount:4000,currency:'INR',beneficiaryId,occurredAt:new Date(Date.now() - 86400000).toISOString()}}})
    expect(history.ok()).toBeTruthy()
  }
  await page.getByLabel('Amount',{exact:true}).fill('450000')
  await page.getByRole('combobox',{name:'Beneficiary bank account (optional)',exact:true}).selectOption(beneficiaryId)
  await page.getByRole('button',{name:'Record transaction',exact:true}).last().click()
  await expect(page.getByText(/Scoring runs in the background/)).toBeVisible()
  const list = await request.get(api + '/transactions?accountId=' + accountId,{headers})
  const transaction = (await list.json()).content[0]
  let caseId = ''
  await expect.poll(async () => {
    const cases = await request.get(api + '/investigations',{headers})
    const result = (await cases.json()).find((item: {transaction_id:string}) => item.transaction_id === transaction.id)
    caseId = result?.id
    return result?.status
  },{timeout:90000}).toMatch(/MANUAL_REVIEW|PENDING_REVIEW/)

  const report = await request.get(api + '/investigations/' + caseId + '/report',{headers})
  expect(report.ok()).toBeTruthy()
  const reportData = await report.json()
  if (process.env.EXPECT_CHAT_FIXTURE === '1') {
    expect(reportData).toMatchObject({mode:'INVESTIGATOR_CRITIC',verified:true})
    const response = await request.get(api + '/audit/' + caseId + '/history',{headers})
    const states = (await response.json()).map((item: {status:string}) => item.status)
    expect(states.filter((state: string) => state === 'NEEDS_REVISION')).toHaveLength(2)
  }
  expect(reportData.policyEvidence).toEqual(
    expect.arrayContaining([expect.objectContaining({title:'Synthetic transaction monitoring policy',pageNumber:1})])
  )
  const duplicate = await request.post(api + '/investigations',{headers,data:{transactionId:transaction.id}})
  expect((await duplicate.json()).id).toBe(caseId)
  const network = await request.get(api + '/transactions/' + transaction.id + '/network',{headers})
  expect(network.ok()).toBeTruthy()
  expect((await network.json()).relationships).toEqual(
    expect.arrayContaining([expect.objectContaining({account_id:beneficiaryId,kind:'TRANSFER',depth:1})])
  )
  expect((await network.json()).beneficiaryActivity).toMatchObject({
    beneficiary_id:beneficiaryId,transfer_count:2,sender_count:2,source_transfer_count:1,
  })

  await expect(page.getByRole('link',{name:'Review queue'})).toBeVisible()
  await page.goto('/investigations/' + caseId)
  await expect(page.getByText('Synthetic transaction monitoring policy')).toBeVisible()
  await page.getByRole('combobox').selectOption('reject')
  await page.getByLabel('Review notes').fill('Checked the synthetic transaction and available evidence.')
  await page.getByRole('button',{name:'Submit decision'}).click()
  await expect(page.getByText('REJECTED',{exact:true}).first()).toBeVisible()
  await expect(page.getByText('Checked the synthetic transaction and available evidence.')).toBeVisible()

  const invalid = await request.post(api + '/audit/' + caseId + '/approve',
    {headers,data:{note:'Invalid transition'}})
  expect(invalid.status()).toBe(409)

  if (process.env.EXPECT_CHAT_FIXTURE === '1') {
    const prior = await request.post(api + '/transactions',{headers,data:{accountId,
      transaction:{amount:475001,currency:'INR',occurredAt:'2025-01-01T12:10:00Z'}}})
    expect(prior.ok()).toBeTruthy()
    const retryId = (await prior.json()).id
    let failedCaseId = ''
    await expect.poll(async () => {
      const cases = await request.get(api + '/investigations',{headers})
      const failed = (await cases.json()).find((item: {transaction_id:string}) => item.transaction_id === retryId)
      failedCaseId = failed?.id
      return failed?.status
    },{timeout:65000}).toBe('MANUAL_REVIEW')
    const failureHistory = await request.get(api + '/audit/' + failedCaseId + '/history',{headers})
    const stages = await failureHistory.json()
    expect(stages.filter((row: {note?:string}) => row.note === 'Investigation processing failed')).toHaveLength(3)
  }
})

// Exercise event-time replay directly so broker availability does not mask graph or policy regressions.
test('investigation replay excludes links recorded after the subject transfer', async ({request}) => {
  const api = '/api/v1'
  const login = await request.post(api + '/auth/login', {data:{
    email:process.env.ADMIN_EMAIL ?? 'admin@example.test', password:process.env.ADMIN_PASSWORD,
  }})
  expect(login.ok()).toBeTruthy()
  const headers = {Authorization:'Bearer ' + (await login.json()).accessToken}
  expect((await request.post(api + '/documents/demo',{headers})).ok()).toBeTruthy()
  async function account() {
    const response = await request.post(api + '/accounts', {headers,data:{
      bankAccountNumber:'000' + randomInt(100000000, 1000000000),
    }})
    expect(response.status()).toBe(201)
    return (await response.json()).id
  }
  const source = await account()
  const prior = await account()
  const later = await account()
  expect((await request.post(api + '/accounts/' + source + '/relationships', {
    headers,data:{destinationId:later,kind:'MERCHANT'},
  })).status()).toBe(204)
  for (const [hours,beneficiaryId] of [[48,prior],[2,later]]) {
    const response = await request.post(api + '/transactions',{headers,data:{accountId:source,transaction:{
      amount:4000,currency:'INR',occurredAt:new Date(Date.now() - Number(hours)*3600000).toISOString(),beneficiaryId,
    }}})
    expect(response.status()).toBe(201)
  }
  const subject = await request.post(api + '/transactions',{headers,data:{accountId:source,transaction:{
    amount:4000,currency:'INR',occurredAt:new Date(Date.now() - 24*3600000).toISOString(),
  }}})
  expect(subject.status()).toBe(201)
  const transactionId = (await subject.json()).id
  expect((await request.post(api + '/anomaly/score',{headers,data:{transactionId}})).ok()).toBeTruthy()
  const created = await request.post(api + '/investigations',{headers,data:{transactionId}})
  expect(created.ok()).toBeTruthy()
  const {id} = await created.json()
  const reportPath = api + '/investigations/' + id + '/report'
  await expect.poll(async () => (await request.get(reportPath,{headers})).ok(),{timeout:90000}).toBe(true)
  const report = await (await request.get(reportPath,{headers})).json()
  expect(report.relationships).toEqual(expect.arrayContaining([
    expect.objectContaining({account_id:prior,kind:'TRANSFER'}),
  ]))
  expect(report.relationships.map((row: {account_id:string}) => row.account_id)).not.toContain(later)
  expect(report.policyEvidence).toEqual(expect.arrayContaining([
    expect.objectContaining({title:'Synthetic transaction monitoring policy'}),
  ]))
  expect(report.policyEvidence.every((row: {scope:string}) => row.scope === 'Synthetic demo only')).toBe(true)
  const live = await (await request.get(api + '/accounts/' + source + '/relationships',{headers})).json()
  expect(live.map((row: {account_id:string}) => row.account_id)).toContain(later)
})

// TECHNICAL OVERVIEW
//
// Responsibility
// Tests the transaction review workflow across the
// running services.
//
// How the file fits into FinGuard
// It seeds synthetic data, records an unusual transfer
// in the browser, waits for a case, checks evidence and
// permissions, and records an audit rejection. Fixture
// mode also checks revisions and provider failure
// recovery.
//
// Why the boundary exists
// The project needs evidence that the real
// transaction-to-audit workflow works across services.
//
// Execution and data flow
// This browser test creates synthetic transactions
// through normal application paths and checks
// asynchronous scoring and investigation, role
// permissions and a recorded platform admin decision. A fixture
// mode also verifies bounded error recovery.
//
// Design reasoning and trade-offs
// The test covers integration among browser, API, broker
// and persistence. It requires a running stack and
// intentionally allows asynchronous completion time.
//
// First place to read
// Exercise the deployed application through a browser
// session.
//
// Second place to read
// Scoring and investigation are asynchronous, so poll
// for a bounded expected outcome.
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


// What this does: Tests the transaction review workflow across the running services.
// How it works: It seeds synthetic data, records an unusual transfer in the browser, waits for a case, checks evidence and permissions, and records an audit rejection. Fixture mode also checks revisions and provider failure recovery.

// Why this file is needed: The project needs evidence that the real transaction-to-audit workflow works across services.

// Beginner explanation: A browser test submits a suspicious transfer and checks that the permitted reviewer can make a decision and see it recorded.
