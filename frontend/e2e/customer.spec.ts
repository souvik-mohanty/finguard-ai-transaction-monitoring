import { expect, test, type APIRequestContext } from '@playwright/test'
import { randomUUID } from 'node:crypto'

const api = '/api/v1'

async function register(request: APIRequestContext) {
  const customer = {email: randomUUID() + '@example.test', password: randomUUID()}
  const registration = await request.post(api + '/auth/register', {data: {...customer, role: 'ADMIN'}})
  expect(registration.status()).toBe(201)
  const {id, roles} = await registration.json()
  // Signup chooses the role on the server, even if a caller submits a role field.
  expect(roles).toEqual(['OWNER'])
  const login = await request.post(api + '/auth/login', {data: customer})
  expect(login.status()).toBe(200)
  return {...customer, id, headers: {Authorization: 'Bearer ' + (await login.json()).accessToken}}
}

test('customer owners can see their own scores and cannot reach another workspace', async ({page, request}) => {
  const first = await register(request)
  const second = await register(request)
  const bankAccountNumber = '000123456789'
  const account = await request.post(api + '/accounts', {headers: first.headers, data: {bankAccountNumber}})
  expect(account.status()).toBe(201)
  const {id: accountId} = await account.json()
  const payload = {bankAccountNumber, transaction: {amount: 4000, currency: 'INR', occurredAt: new Date().toISOString()}}

  const created = await request.post(api + '/transactions', {headers: first.headers, data: payload})
  expect(created.status()).toBe(201)
  const {id} = await created.json()
  const path = api + '/transactions/' + id
  const scores = path + '/anomaly'

  // Use real IDs to catch missing ownership rules and leakage through search or totals.
  expect((await request.get(path, {headers: second.headers})).status()).toBe(404)
  expect((await request.get(scores, {headers: second.headers})).status()).toBe(404)
  expect((await request.get(api + '/transactions/account/' + accountId, {headers: second.headers})).status()).toBe(404)
  expect((await request.post(api + '/transactions', {headers: second.headers, data: payload})).status()).toBe(404)
  expect((await request.post(api + '/accounts', {headers: second.headers, data: {ownerId: first.id, bankAccountNumber}})).status()).toBe(403)
  expect((await request.get(api + '/investigations', {headers: first.headers})).status()).toBe(403)
  expect((await request.get(path + '/network', {headers: first.headers})).status()).toBe(403)
  const otherList = await request.get(api + '/transactions', {headers: second.headers})
  expect(await otherList.json()).toMatchObject({content: [], totalElements: 0})

  const scoreResult = await request.get(scores, {headers: first.headers})
  expect(scoreResult.status()).toBe(200)
  expect(['PENDING', 'SCORED']).toContain((await scoreResult.json()).status)
  await expect.poll(async () => {
    const response = await request.get(scores, {headers: first.headers})
    return response.ok() ? await response.json() : {}
  }, {timeout: 30000}).toMatchObject({
    transaction_id: id, status: 'SCORED', score: expect.any(Number), risk: expect.any(String),
    scored_at: expect.any(String), explanation: expect.any(String), model_version: expect.any(String),
  })

  await page.goto('/transactions/' + id)
  await page.getByLabel('Email').fill(first.email)
  await page.getByLabel('Password').fill(first.password)
  await page.getByRole('button', {name: 'Sign in', exact: true}).click()
  await expect(page.getByRole('heading', {name: 'Anomaly score'})).toBeVisible()
  await expect(page.getByText('Model score', {exact: true})).toBeVisible()
  await expect(page.getByRole('link', {name: 'Review queue'})).toHaveCount(0)
})

test('re-imports confirmed rows without duplicating transactions or losing leading zeros', async ({request}) => {
  const customer = await register(request)
  const bankAccountNumber = '000411100234'
  const debit = {date: '2025-01-15', amount: '240.50', currency: 'INR', direction: 'DEBIT',
    description: 'Debit card purchase', reference: '000888'}
  const payload = {bankAccountNumber, rows: [debit, debit]}
  const submit = () => request.post(api + '/statements/import', {headers: customer.headers, data: payload})
  const responses = await Promise.all([submit(), submit()])
  const results = await Promise.all(responses.map(async response => {
    expect(response.status()).toBe(200)
    return response.json()
  }))
  expect(results.map(result => result.imported).sort()).toEqual([0, 2])
  expect(results.map(result => result.duplicates).sort()).toEqual([0, 2])
  expect(results[0].accountId).toBe(results[1].accountId)
  const accounts = await request.get(api + '/accounts', {headers: customer.headers})
  expect(await accounts.json()).toMatchObject([{id: results[0].accountId, bankAccountNumber}])

  const transactions = await request.get(api + '/transactions', {headers: customer.headers})
  expect(await transactions.json()).toMatchObject({totalElements: 2, content: [
    {statementDirection: 'DEBIT', statementReference: '000888'},
    {statementDirection: 'DEBIT', statementReference: '000888'},
  ]})
})

function statementPdf(account: string) {
  const stream = [
    'BT /F1 12 Tf 40 720 Td 20 TL',
    '(SYNTHETIC BANK STATEMENT) Tj T*',
    ('(Account Number: ' + account + ') Tj T*'),
    '(Currency: INR) Tj T*',
    '(Posting Date     Description     Reference     Debit INR     Credit INR) Tj T*',
    '(2025-01-15       CARD PURCHASE   ABC001        240.50        -) Tj T*',
    '(2025-01-16       PAYROLL         ABC002        -             4000.00) Tj ET',
  ].join('\n')
  const objects = [
    '<< /Type /Catalog /Pages 2 0 R >>',
    '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>',
    '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>',
    '<< /Length ' + stream.length + ' >>\nstream\n' + stream + '\nendstream',
  ]
  let body = '%PDF-1.4\n'
  const offsets = objects.map((object, index) => {
    const offset = body.length
    body += (index + 1) + ' 0 obj\n' + object + '\nendobj\n'
    return offset.toString().padStart(10, '0') + ' 00000 n \n'
  })
  return Buffer.from(body + 'xref\n0 6\n0000000000 65535 f \n' + offsets.join('')
    + 'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n' + body.length + '\n%%EOF\n')
}

test('uploads a PDF through local Ollama, reviews it, and opens a transaction score', async ({page, request}) => {
  test.skip(process.env.EXPECT_STATEMENT_OLLAMA !== '1', 'Enable with the native Ollama stack running')
  test.setTimeout(220000)
  const customer = await register(request)
  const accountNumber = '000411100234'
  await page.goto('/transactions')
  await page.getByLabel('Email').fill(customer.email)
  await page.getByLabel('Password').fill(customer.password)
  await page.getByRole('button', {name: 'Sign in', exact: true}).click()
  await page.getByRole('button', {name: 'Upload statement'}).click()
  await page.getByLabel('Bank statement PDF').setInputFiles({
    name: 'synthetic-statement.pdf', mimeType: 'application/pdf', buffer: statementPdf(accountNumber),
  })
  const preview = page.waitForResponse(response => response.url().endsWith('/statements/preview'), {timeout: 185000})
  await page.getByRole('button', {name: 'Extract transactions'}).click()
  expect((await preview).status()).toBe(200)
  await expect(page.getByLabel('Bank account number')).toHaveValue(accountNumber)
  await expect(page.getByLabel('Amount 1', {exact: true})).toHaveValue('240.50')
  await expect(page.getByLabel('Direction 2', {exact: true})).toHaveValue('CREDIT')
  await page.getByRole('button', {name: 'Import 2 transactions'}).click()
  await expect(page.getByText('2 imported, 0 previously imported.')).toBeVisible()
  await page.getByRole('link', {name: 'View first imported transaction'}).click()
  await expect(page.getByRole('heading', {name: 'Anomaly score'})).toBeVisible()
  await expect(page.locator('dd').getByText(accountNumber, {exact: true})).toBeVisible()
  await expect(page.getByText('Model score', {exact: true})).toBeVisible({timeout: 35000})
  await expect(page.getByText(/This statement gives a posting date only/)).toBeVisible()
})

// Beginner explanation
// The test signs up two customers and records a transaction for the first.
// It checks that the other customer cannot open or submit data for that account.
// It signs in through the browser and checks that the first customer can read the score.
