import { StrictMode, createContext, useContext, useEffect, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter, Link, Navigate, NavLink, Outlet, Route, Routes, useParams } from 'react-router-dom'
import { Activity, ArrowDownUp, BookOpen, ChevronLeft, ChevronRight, ClipboardCheck, LayoutDashboard,
  LogOut, Plus, RefreshCw, Search, Shield, TriangleAlert } from 'lucide-react'
import { Area, AreaChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { api, clearToken, getToken, message, putToken, useData } from './api'
import './style.css'

type User = {id: string; email: string; roles: string[]}
type Transaction = {id: string; accountId: string; amount: number; currency: string; occurredAt: string; status: string;
  statementDirection?: 'DEBIT' | 'CREDIT'; statementDescription?: string; statementReference?: string}
type ResultPage = {content: Transaction[]; totalPages: number; totalElements: number}
type Score = {score: number; risk: string; model_version: string}
type ScoreView = {status: 'PENDING' | 'SCORED' | 'VOIDED'; explanation: string} &
  (Score & {status: 'SCORED'; scored_at: string} | {status: 'PENDING' | 'VOIDED'})
type Account = {id: string; bankAccountNumber: string | null}
type StatementRow = {date: string; amount: string; currency: string; direction: 'DEBIT' | 'CREDIT';
  description: string; reference: string}
type StatementPreview = {bankAccountNumber: string | null; rows: StatementRow[]}
type StatementResult = {imported: number; duplicates: number; transactionIds: string[]}
type Case = Score & {id: string; transaction_id: string; status: string; updated_at: string; report?: Report}
type Passage = {id: string; documentId: string; title: string; version: string; pageNumber: number; content: string}
type Relation = {account_id: string; via: string; kind: string; depth: number}
type BeneficiaryActivity = {beneficiary_id: string; sender_count: number; transfer_count: number;
  source_transfer_count: number; high_risk_count: number}
type LinkedTransaction = {id: string; risk?: string}
type Report = {mode: string; draft: {summary: string; findings: {claim: string; evidenceIds: string[]}[]};
  verified: boolean; verification: string; transaction: {amount: number; currency: string; occurred_at: string;
    beneficiary_activity_prior_30_days?: BeneficiaryActivity};
  accountHistory: {id: string; amount: number; currency: string; occurred_at: string}[];
  relationships: Relation[]; policyEvidence: Passage[]}
type History = {actor?: string; status: string; note?: string; created_at: string}
type Document = {id: string; title: string; version: string; scope: string; effective_date?: string}
type Overview = {totals: {transactions: number; high_risk: number; pending: number; approved: number};
  trend: {day: string; count: number}[]}

const Auth = createContext<User | undefined>(undefined)
const useUser = () => useContext(Auth)!
const currency = (amount: number, code: string) => new Intl.NumberFormat('en-IN', {style:'currency', currency:code}).format(amount)
const date = (stamp: string) => new Date(stamp).toLocaleString()
const short = (id: string) => id.slice(0, 8)
const data = (event: FormEvent<HTMLFormElement>) => Object.fromEntries(new FormData(event.currentTarget))

function Status({ value }: {value: string}) {
  return <span className={'badge ' + (value === 'HIGH' || value === 'REJECTED' ? 'danger' :
    value === 'APPROVED' || value === 'NORMAL' ? 'success' :
    value.includes('REVIEW') || value === 'ESCALATED' ? 'warning' : '')}>{value.replaceAll('_', ' ')}</span>
}

function State({error, children}: {error?: string; children?: ReactNode}) {
  return error ? <p className="notice error" role="alert">{error}</p> :
    children ?? <p className="notice" role="status">Loading…</p>
}
function Header({title, description, children}: {title:string; description:string; children?:ReactNode}) {
  return <header className="page-header"><div><h1>{title}</h1><p>{description}</p></div>{children}</header>
}
function Brand() {
  return <div className="brand"><div className="brand-icon"><Shield size={21} /></div><div>FinGuard<span> AI</span></div></div>
}

function Login({onLogin}: {onLogin: (user: User) => void}) {
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [signup, setSignup] = useState(false)
  const {data: localCredentials} = useData<{role: string; email: string; password: string}[]>('/auth/local-credentials')

  async function signIn(credentials: {email: FormDataEntryValue; password: FormDataEntryValue}) {
    setBusy(true); setError('')
    try {
      if (signup) await api.post('/auth/register', credentials)
      const {data: result} = await api.post<{accessToken:string}>('/auth/login', credentials)
      putToken(result.accessToken)
      onLogin((await api.get<User>('/auth/me')).data)
    } catch (failure) { clearToken(); setError(message(failure)) }
    finally { setBusy(false) }
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const {email, password} = data(event)
    void signIn({email, password})
  }

  return <main className="login"><div className="panel login-card"><Brand /><h1>{signup ? 'Create your workspace' : 'Sign in'}</h1>
    <p>{signup ? 'Register to submit transactions and view your risk scores.' :
      'Access your transaction monitoring workspace.'}</p>
    <form onSubmit={submit}><label>Email<input name="email" type="email" required autoComplete="username" /></label>
      <label>Password<input name="password" type="password" required minLength={signup ? 12 : undefined}
        maxLength={72} autoComplete={signup ? 'new-password' : 'current-password'} /></label>
      {error && <State error={error} />}<button className="primary" disabled={busy}>
        {signup ? 'Create workspace' : 'Sign in'}
      </button>
      <button type="button" className="secondary" disabled={busy} onClick={() => {setSignup(!signup); setError('')}}>
        {signup ? 'Back to sign in' : 'Create a customer workspace'}
      </button>
    </form>
    {!signup && localCredentials?.length ? <section className="login-credentials" aria-label="Local login credentials">
      {localCredentials.map(account => <div key={account.role}>
        <h2>{account.role}</h2>
        <dl><dt>Email</dt><dd><code>{account.email}</code></dd>
          <dt>Password</dt><dd><code>{account.password}</code></dd></dl>
        <button className="secondary" type="button" disabled={busy}
          onClick={() => void signIn({email: account.email, password: account.password})}>
          Use {account.role}
        </button>
      </div>)}
    </section> : null}
  </div></main>
}

function Shell({onLogout}: {onLogout: () => void}) {
  const user = useUser()
  const links = user.roles.includes('ADMIN')
    ? [['/', 'Overview', LayoutDashboard], ['/transactions','Transactions',ArrowDownUp],
      ['/investigations','Investigations',ClipboardCheck], ['/documents','Evidence library',BookOpen],
      ['/audit','Review queue',Shield]] as const
    : [['/transactions','Transactions and scores',ArrowDownUp]] as const
  return <div className="shell"><aside className="sidebar"><Brand /><nav>
    {links.map(([path,label,Icon]) => <NavLink key={path} to={path} end={path === '/'}><Icon size={18} />{label}</NavLink>)}
  </nav><div className="sidebar-footer"><div className="avatar">{user.email.slice(0,2).toUpperCase()}</div>
    <div className="identity"><strong>{user.email}</strong><small>{user.roles.includes('ADMIN') ? 'Platform admin' : 'Customer owner'}</small></div>
    <button className="icon-button" onClick={onLogout} aria-label="Sign out"><LogOut size={17}/></button>
  </div></aside><main className="workspace"><Outlet /></main></div>
}

function Dashboard() {
  const overview = useData<Overview>('/dashboard')
  const cases = useData<Case[]>('/investigations')
  const totals = overview.data?.totals
  const cards = totals && [[Activity,'Recorded transactions',totals.transactions],[TriangleAlert,'High-risk scores',totals.high_risk],
    [ClipboardCheck,'Awaiting review',totals.pending],[Shield,'Approved cases',totals.approved]] as const
  return <><Header title="Monitoring overview" description="Track transaction activity, risk scores, and review decisions.">
    <button className="secondary" onClick={() => {overview.refresh(); cases.refresh()}}><RefreshCw size={16}/>Refresh</button></Header>
    <State error={overview.error}>{cards && <><div className="metrics">{cards.map(([Icon,label,value]) =>
      <article className="panel metric" key={label}><span className="metric-icon"><Icon size={18}/></span>
        <p>{label}</p><strong>{value.toLocaleString()}</strong></article>)}</div>
      <section className="panel chart"><h2>Daily transaction activity</h2><p>Recorded transactions over the last 14 days</p>
        <ResponsiveContainer width="100%" height={245}><AreaChart data={overview.data?.trend} margin={{top:12,right:12,bottom:4,left:-25}}>
          <CartesianGrid vertical={false} stroke="#e8eef0" /><XAxis dataKey="day" tickFormatter={d => d.slice(5)} minTickGap={24} />
          <YAxis allowDecimals={false} /><Tooltip /><Area type="monotone" dataKey="count" name="Transactions"
            stroke="#167762" fill="#d8eee6" strokeWidth={2} /></AreaChart></ResponsiveContainer></section></>}</State>
    <section className="panel"><div className="section-title"><h2>Recent investigations</h2><Link to="/investigations">View investigations <ChevronRight size={16}/></Link></div>
      <State error={cases.error}>{cases.data && <CaseTable cases={cases.data.slice(0,5)} />}</State></section></>
}

function StatementForm({onImported}: {onImported: () => void}) {
  const [file, setFile] = useState<File>()
  const [number, setNumber] = useState('')
  const [rows, setRows] = useState<(StatementRow & {key: number})[]>([])
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [result, setResult] = useState<StatementResult>()

  function edit(key: number, row: Partial<StatementRow>) {
    setRows(current => current.map(item => item.key === key ? {...item, ...row} : item))
  }

  async function preview(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!file) return
    setBusy(true); setError(''); setResult(undefined); setRows([])
    try {
      const body = new FormData()
      body.append('file', file)
      const {data: draft} = await api.post<StatementPreview>('/statements/preview', body, {timeout: 180000})
      setNumber(draft.bankAccountNumber ?? '')
      setRows(draft.rows.map((row, key) => ({...row, key})))
    } catch (failure) {setError(message(failure))}
    finally {setBusy(false)}
  }

  async function confirm(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError('')
    try {
      const response = await api.post<StatementResult>('/statements/import', {
        bankAccountNumber: number,
        rows: rows.map(({key: _key, ...row}) => row),
      })
      setResult(response.data); setRows([])
      onImported()
    } catch (failure) {setError(message(failure))}
    finally {setBusy(false)}
  }

  return <section className="panel form-panel"><h2>Upload bank statement</h2>
    <p>Choose an unlocked PDF with selectable text. Local Ollama prepares a draft for you to check before importing.</p>
    <form onSubmit={preview} className="form-row">
      <label>Bank statement PDF<input type="file" accept=".pdf,application/pdf" required disabled={busy}
        onChange={event => {setFile(event.target.files?.[0]); setRows([]); setResult(undefined); setError('')}} /></label>
      <button className="secondary" disabled={busy || !file}>{busy && !rows.length ? 'Reading PDF…' : 'Extract transactions'}</button>
    </form>
    {!!rows.length && <form onSubmit={confirm}>
      <p>Compare every row with the statement. Correct or remove any inaccurate rows before saving.</p>
      <label>Bank account number<input value={number} onChange={event => setNumber(event.target.value)}
        inputMode="numeric" pattern="[0-9]{6,34}" required disabled={busy} /></label>
      <div className="table-wrap statement-table"><table><thead><tr>
        <th>Date</th><th>Amount</th><th>Currency</th><th>Direction</th><th>Description</th><th>Reference</th><th></th>
      </tr></thead><tbody>{rows.map((row, index) => <tr key={row.key}>
        <td><input aria-label={'Date ' + (index + 1)} type="date" value={row.date} required disabled={busy}
          onChange={event => edit(row.key, {date: event.target.value})} /></td>
        <td><input aria-label={'Amount ' + (index + 1)} value={row.amount} inputMode="decimal"
          pattern={'[0-9]{1,17}(\\.[0-9]{1,2})?'} required disabled={busy}
          onChange={event => edit(row.key, {amount: event.target.value})} /></td>
        <td><input aria-label={'Currency ' + (index + 1)} value={row.currency} pattern="[A-Z]{3}" required disabled={busy}
          onChange={event => edit(row.key, {currency: event.target.value.toUpperCase()})} /></td>
        <td><select aria-label={'Direction ' + (index + 1)} value={row.direction} disabled={busy}
          onChange={event => edit(row.key, {direction: event.target.value === 'DEBIT' ? 'DEBIT' : 'CREDIT'})}>
          <option value="DEBIT">Debit</option><option value="CREDIT">Credit</option></select></td>
        <td><input aria-label={'Description ' + (index + 1)} value={row.description ?? ''} maxLength={240} disabled={busy}
          onChange={event => edit(row.key, {description: event.target.value})} /></td>
        <td><input aria-label={'Reference ' + (index + 1)} value={row.reference ?? ''} maxLength={120} disabled={busy}
          onChange={event => edit(row.key, {reference: event.target.value})} /></td>
        <td><button type="button" className="secondary" aria-label={'Remove row ' + (index + 1)} disabled={busy}
          onClick={() => setRows(current => current.filter(item => item.key !== row.key))}>Remove</button></td>
      </tr>)}</tbody></table></div>
      <button className="primary" disabled={busy}>Import {rows.length} {rows.length === 1 ? 'transaction' : 'transactions'}</button>
    </form>}
    {error && <State error={error}/>}
    {result && <p role="status" className="notice">{result.imported} imported, {result.duplicates} previously imported.
      {result.transactionIds.length > 0 && <> <Link to={'/transactions/' + result.transactionIds[0]}>View first imported transaction</Link></>}
    </p>}
  </section>
}

function TransactionForm({onCreated, accounts}: {onCreated: () => void; accounts: ReturnType<typeof useData<Account[]>>}) {
  const [account, setAccount] = useState('')
  const [number, setNumber] = useState('')
  const [result, setResult] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const legacy = accounts.data?.some(item => item.id === account && !item.bankAccountNumber)
  async function saveBankNumber() {
    setBusy(true); setError(''); setResult('')
    try {
      const body = {bankAccountNumber: number}
      const response = legacy ? await api.put<Account>('/accounts/' + account + '/bank-number', body) :
        await api.post<Account>('/accounts', body)
      setAccount(response.data.id)
      setNumber('')
      accounts.refresh()
    }
    catch (failure) {setError(message(failure))} finally {setBusy(false)}
  }
  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError(''); setResult('')
    const form = data(event)
    try {
      const occurredAt = form.time ? new Date(String(form.time)).toISOString() : new Date().toISOString()
      const response = await api.post<Transaction>('/transactions', {accountId:account,
        transaction:{amount:Number(form.amount),currency:form.currency,occurredAt,
          beneficiaryId:form.beneficiaryId || null,location:form.location || null}})
      setResult(response.data.id)
      onCreated()
    } catch (failure) {setError(message(failure))} finally {setBusy(false)}
  }
  return <section className="panel form-panel"><h2>Record transaction</h2><form onSubmit={create}>
    <div className="form-row"><label>Bank account<select required value={account} onChange={e => setAccount(e.target.value)}>
      <option value="">Select an account</option>{accounts.data?.map(item => <option key={item.id} value={item.id}>
        {item.bankAccountNumber ?? 'Legacy account'}
      </option>)}</select></label>
      <label>Bank account number<input inputMode="numeric" value={number} onChange={e => setNumber(e.target.value)} /></label>
      <button type="button" className="secondary" disabled={busy || !/^[0-9]{6,34}$/.test(number)}
        onClick={saveBankNumber}>{legacy ? 'Link bank number' : 'Create account'}</button></div>
    <div className="form-row"><label>Amount<input name="amount" type="number" min=".01" step=".01" required /></label>
      <label>Currency<input name="currency" pattern="[A-Z]{3}" defaultValue="INR" required /></label>
      <label>Occurrence time<input name="time" type="datetime-local" /></label></div>
    <div className="form-row"><label>Beneficiary bank account (optional)<select name="beneficiaryId">
      <option value="">None</option>{accounts.data?.filter(item => item.id !== account).map(item =>
        <option key={item.id} value={item.id}>{item.bankAccountNumber ?? 'Legacy account'}</option>)}
    </select></label>
      <label>Location (optional)<input name="location" maxLength={80} /></label></div>
    {error && <State error={error} />}{result && <p role="status" className="notice">
      Transaction recorded. Scoring runs in the background. <Link to={'/transactions/' + result}>View score</Link>
    </p>}
    <button className="primary" disabled={busy}>Record transaction</button></form></section>
}

function Transactions() {
  const [form, setForm] = useState<'manual' | 'statement'>()
  const accounts = useData<Account[]>('/accounts')
  const [filter, setFilter] = useState('')
  const [page, setPage] = useState(0)
  const result = useData<ResultPage>('/transactions?size=20&page=' + page + filter)
  return <><Header title="Transactions" description="Review recorded transfers and their scoring status.">
    <div className="form-row">
      <button className="secondary" onClick={() => setForm(form === 'manual' ? undefined : 'manual')}><Plus size={18}/>Record transaction</button>
      <button className="primary" onClick={() => setForm(form === 'statement' ? undefined : 'statement')}>Upload statement</button>
    </div></Header>
    {form === 'manual' && <TransactionForm onCreated={result.refresh} accounts={accounts}/>}
    {form === 'statement' && <StatementForm onImported={() => {setPage(0); setFilter(''); result.refresh(); accounts.refresh()}}/>}
    <section className="panel"><form className="filters" onSubmit={event => {
      event.preventDefault()
      const params = new URLSearchParams()
      Object.entries(data(event)).forEach(([key,value]) => {
        if (value) params.set(key, key === 'from' || key === 'to' ? new Date(String(value)).toISOString() : String(value))
      })
      setPage(0); setFilter(params.size ? '&' + params.toString() : '')
    }}>
      <label>Bank account<select name="accountId"><option value="">All accounts</option>
        {accounts.data?.map(item => <option key={item.id} value={item.id}>{item.bankAccountNumber ?? 'Legacy account'}</option>)}
      </select></label>
      <label>Status<select name="status"><option value="">All statuses</option><option>RECORDED</option><option>VOIDED</option></select></label>
      <label>Minimum<input name="minAmount" type="number" min="0" step=".01" /></label>
      <label>Maximum<input name="maxAmount" type="number" min="0" step=".01" /></label>
      <label>From<input name="from" type="datetime-local" /></label>
      <label>To<input name="to" type="datetime-local" /></label>
      <button className="secondary"><Search size={16}/>Apply</button></form>
      <State error={result.error}>{result.data && <><div className="table-wrap"><table><thead><tr><th>Transaction</th><th>Account</th><th>Amount</th><th>Occurred</th><th>Status</th></tr></thead><tbody>
        {result.data.content.map(tx => <tr key={tx.id}><td><Link to={'/transactions/' + tx.id}>{short(tx.id)}</Link></td>
          <td className="mono">{accounts.data?.find(item => item.id === tx.accountId)?.bankAccountNumber ?? '—'}</td>
          <td>{currency(tx.amount,tx.currency)} {tx.statementDirection && <small>{tx.statementDirection}</small>}</td>
          <td>{tx.statementDirection ? tx.occurredAt.slice(0,10) : date(tx.occurredAt)}</td>
          <td><Status value={tx.status}/></td></tr>)}</tbody></table></div>
        {!result.data.content.length && <p className="notice">No transactions match these filters.</p>}
        <Pager page={page} setPage={setPage} hasNext={page + 1 < result.data.totalPages} /></>}</State></section></>
}

function Pager({page,setPage,hasNext}: {page:number;setPage:(value:number)=>void;hasNext:boolean}) {
  return <div className="pager"><button className="icon-button" disabled={page === 0} onClick={() => setPage(page - 1)} aria-label="Previous page"><ChevronLeft size={18}/></button>
    <span>Page {page + 1}</span><button className="icon-button" disabled={!hasNext} onClick={() => setPage(page + 1)} aria-label="Next page"><ChevronRight size={18}/></button></div>
}

function Network({relations}: {relations: Relation[]}) {
  if (!relations.length) return <p className="notice">No account connections recorded.</p>
  return <ul className="evidence-list">{relations.map((edge,index) => <li key={index}>
    <span className="mono">{short(edge.via)} → {short(edge.account_id)}</span> <Status value={edge.kind}/> <small>Depth {edge.depth}</small></li>)}</ul>
}

function BeneficiaryHistory({activity}: {activity?: Partial<BeneficiaryActivity>}) {
  if (!activity?.beneficiary_id) return null
  return <><h3>Beneficiary activity in the prior 30 days</h3>
    <dl><dt>Distinct senders</dt><dd>{activity.sender_count}</dd>
      <dt>Recorded transfers to this beneficiary</dt><dd>{activity.transfer_count}</dd>
      <dt>Transfers from the source account</dt><dd>{activity.source_transfer_count}</dd>
      <dt>Transfers with a high anomaly score</dt><dd>{activity.high_risk_count}</dd></dl></>
}

function TransactionDetails() {
  const {id} = useParams()
  const transaction = useData<Transaction>('/transactions/' + id)
  const accounts = useData<Account[]>('/accounts')
  const {data: score, error: scoreError, refresh: refreshScore} = useData<ScoreView>('/transactions/' + id + '/anomaly')
  const admin = useUser().roles.includes('ADMIN')
  // Poll for up to one minute while a score is pending. The manual button remains available.
  useEffect(() => {
    if (score?.status !== 'PENDING') return
    const timer = window.setInterval(refreshScore, 3000)
    const deadline = window.setTimeout(() => window.clearInterval(timer), 60000)
    return () => {window.clearInterval(timer); window.clearTimeout(deadline)}
  }, [id, score?.status, refreshScore])
  const network = useData<{relationships: Relation[]; connectedTransactions: LinkedTransaction[];
    beneficiaryActivity: Partial<BeneficiaryActivity>}>(admin ? '/transactions/' + id + '/network' : null)
  const t = transaction.data
  const flagged = network.data?.connectedTransactions.filter(tx => tx.risk === 'HIGH') ?? []
  return <><Link className="back" to="/transactions"><ChevronLeft size={16}/>Transactions</Link>
    <Header title={'Transaction ' + short(id ?? '')} description={id ?? ''}>
      <button className="secondary" onClick={refreshScore}><RefreshCw size={16}/>Refresh score</button></Header>
    <State error={transaction.error}>{t && <div className="details-grid"><section className="panel form-panel"><h2>Transaction details</h2>
      <dl><dt>Amount</dt><dd>{currency(t.amount,t.currency)}</dd><dt>Bank account</dt>
      <dd className="mono">{accounts.data?.find(item => item.id === t.accountId)?.bankAccountNumber ?? 'Unavailable'}</dd>
      <dt>{t.statementDirection ? 'Posting date' : 'Occurred'}</dt>
      <dd>{t.statementDirection ? t.occurredAt.slice(0,10) : date(t.occurredAt)}</dd>
      {t.statementDirection && <><dt>Direction</dt><dd>{t.statementDirection}</dd></>}
      {t.statementDescription && <><dt>Description</dt><dd>{t.statementDescription}</dd></>}
      {t.statementReference && <><dt>Bank reference</dt><dd>{t.statementReference}</dd></>}
      <dt>Status</dt><dd><Status value={t.status}/></dd></dl></section>
      <section className="panel form-panel"><h2>Anomaly score</h2><State error={scoreError}>
        {score && <div aria-live="polite">
          <Status value={score.status === 'SCORED' ? score.risk : score.status}/>
          <p>{score.explanation}</p>
          {score.status === 'SCORED' && <dl>
            <dt>Model score</dt><dd className="big">{score.score.toFixed(3)}</dd>
            <dt>Scored at</dt><dd>{date(score.scored_at)}</dd>
            <dt>Model version</dt><dd className="mono">{score.model_version}</dd>
          </dl>}
        </div>}
      </State></section></div>}</State>
    {admin && t && <section className="panel form-panel"><h2>Account relationships</h2><State error={network.error}>
      {network.data && <><Network relations={network.data.relationships}/>
        <BeneficiaryHistory activity={network.data.beneficiaryActivity}/>
        {flagged.length > 0 && <><h3>High-risk transactions on connected accounts</h3>
          <ul className="evidence-list">{flagged.map(tx => <li key={tx.id}>
            <Link to={'/transactions/' + tx.id}>{short(tx.id)}</Link></li>)}</ul></>}</>}</State></section>}</>
}

function CaseTable({cases}: {cases: Case[]}) {
  if (!cases.length) return <p className="notice">No investigations to display.</p>
  return <div className="table-wrap"><table><thead><tr><th>Investigation</th><th>Transaction</th><th>Risk</th><th>Score</th><th>Status</th><th>Updated</th></tr></thead>
    <tbody>{cases.map(c => <tr key={c.id}><td><Link to={'/investigations/' + c.id}>{short(c.id)}</Link></td>
      <td><Link to={'/transactions/' + c.transaction_id}>{short(c.transaction_id)}</Link></td><td><Status value={c.risk}/></td>
      <td>{c.score.toFixed(3)}</td><td><Status value={c.status}/></td><td>{date(c.updated_at)}</td></tr>)}</tbody></table></div>
}

function Cases({audit = false}: {audit?: boolean}) {
  const [page, setPage] = useState(0)
  const results = useData<Case[]>((audit ? '/audit/pending' : '/investigations') + '?page=' + page)
  return <><Header title={audit ? 'Review queue' : 'Investigations'} description={audit ?
    'Review flagged transactions and record an audit decision.' : 'Review case status, evidence, and investigation history.'}>
    <button className="secondary" onClick={results.refresh}><RefreshCw size={16}/>Refresh</button></Header>
    <section className="panel"><State error={results.error}>{results.data && <>
      <CaseTable cases={results.data}/><Pager page={page} setPage={setPage} hasNext={results.data.length === 50}/></>}</State></section></>
}

function Passages({passages}: {passages: Passage[]}) {
  return passages.length ? <ul className="evidence-list">{passages.map(p => <li key={p.id}>
    <strong>{p.title}</strong><small>Version {p.version} · Page {p.pageNumber} · Evidence {short(p.id)}</small><p>{p.content}</p>
  </li>)}</ul> : <p className="notice">No policy passages found.</p>
}

// The investigation screens display persisted case state and expose authorized actions.
function CaseDetails() {
  const {id} = useParams()
  const user = useUser()
  const result = useData<Case>('/investigations/' + id)
  const history = useData<History[]>('/audit/' + id + '/history')
  const [failure, setFailure] = useState('')
  const [busy, setBusy] = useState(false)
  const item = result.data
  const report = item?.report
  function refresh() { result.refresh(); history.refresh() }
  async function decide(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setFailure('')
    const form = data(event)
    try { await api.post('/audit/' + id + '/' + form.decision, {note:form.note}); refresh() }
    catch (ex) {setFailure(message(ex))} finally {setBusy(false)}
  }
  return <><Link className="back" to="/investigations"><ChevronLeft size={16}/>Investigations</Link>
    <Header title={'Investigation ' + short(id ?? '')} description={id ?? ''}><button className="secondary" onClick={refresh}><RefreshCw size={16}/>Refresh</button></Header>
    <State error={result.error}>{item && <><section className="panel form-panel"><div className="case-status">
      <Status value={item.status}/><Status value={item.risk}/><span>Score {item.score.toFixed(3)}</span>
      <Link to={'/transactions/' + item.transaction_id}>Open transaction</Link></div>
      {report ? <><h2>{report.draft.summary}</h2><p>{report.verification}</p>
        <ul className="evidence-list">{report.draft.findings.map((finding,i) => <li key={i}>{finding.claim}
          <small>Evidence {finding.evidenceIds.map(short).join(', ')}</small></li>)}</ul></> :
        <p className="notice">A report is not available for this case.</p>}</section>
      {report && <><section className="panel form-panel"><h2>Policy evidence</h2><Passages passages={report.policyEvidence}/></section>
        <section className="panel form-panel"><h2>Historical activity</h2>
          {report.accountHistory.length ? <ul className="evidence-list">{report.accountHistory.map(tx => <li key={tx.id}>
            <Link to={'/transactions/' + tx.id}>{short(tx.id)}</Link> · {currency(tx.amount,tx.currency)} · {date(tx.occurred_at)}</li>)}</ul> :
            <p className="notice">No earlier transactions are available for this account.</p>}</section>
        <section className="panel form-panel"><h2>Account connections</h2><Network relations={report.relationships}/>
          <BeneficiaryHistory activity={report.transaction.beneficiary_activity_prior_30_days}/></section></>}
      {user.roles.includes('ADMIN') && ['PENDING_REVIEW','MANUAL_REVIEW'].includes(item.status) &&
        <section className="panel form-panel"><h2>Record decision</h2><form onSubmit={decide}>
          <label>Decision<select name="decision" aria-label="Decision"><option value="approve">Approve</option><option value="reject">Reject</option>
            <option value="escalate">Escalate</option><option value="request-evidence">Request evidence</option></select></label>
          <label>Review notes<textarea rows={3} name="note" maxLength={2000} required /></label>
          {failure && <State error={failure}/>}<button disabled={busy} className="primary">Submit decision</button></form></section>}</>}</State>
    <section className="panel form-panel"><h2>Decision and processing history</h2><State error={history.error}>{history.data &&
      <ul className="evidence-list">{history.data.map((row,i) => <li key={i}><Status value={row.status}/>
        <small>{date(row.created_at)} · {row.actor ? 'Auditor ' + short(row.actor) : 'System'}</small>{row.note && <p>{row.note}</p>}</li>)}</ul>}</State></section></>
}

function Documents() {
  const user = useUser()
  const documents = useData<Document[]>('/documents')
  const [hits, setHits] = useState<Passage[]>()
  const [error, setError] = useState('')
  const [busy,setBusy] = useState(false)
  async function run(action: () => Promise<void>) {
    setBusy(true); setError('')
    try {await action()} catch (failure) {setError(message(failure))} finally {setBusy(false)}
  }
  return <><Header title="Evidence library" description="Search indexed policies and inspect their source passages.">
    {user.roles.includes('ADMIN') && <button className="secondary" disabled={busy} onClick={() => run(async () => {
      await api.post('/documents/demo'); documents.refresh()
    })}>Load demo policy</button>}</Header>
    {error && <State error={error}/>}
    <section className="panel form-panel"><h2>Search passages</h2><form className="form-row" onSubmit={event => {
      event.preventDefault(); const form = data(event)
      run(async () => setHits((await api.post<Passage[]>('/rag/search',{query:form.query,mode:form.mode})).data))
    }}><label>Query<input name="query" required maxLength={2000} /></label><label>Retrieval<select name="mode">
      <option value="rerank">Hybrid + reranking</option><option value="hybrid">Hybrid</option><option value="vector">Semantic</option><option value="keyword">Keyword</option>
    </select></label><button className="primary" disabled={busy}><Search size={16}/>Search</button></form>
    {hits && <Passages passages={hits}/>}</section>
    {user.roles.includes('ADMIN') && <section className="panel form-panel"><h2>Index a PDF</h2>
      <form onSubmit={event => {
        event.preventDefault(); const form = new FormData(event.currentTarget)
        if (!form.get('effectiveDate')) form.delete('effectiveDate')
        run(async () => {await api.post('/documents',form); documents.refresh()})
      }}><div className="form-row"><label>Title<input name="title" required/></label><label>Version<input name="version" required/></label>
        <label>Scope<input name="scope" required/></label></div><div className="form-row"><label>Source URL<input name="sourceUrl" type="url"/></label>
        <label>Effective date<input name="effectiveDate" type="date"/></label><label>PDF<input name="file" type="file" required accept="application/pdf"/></label></div>
        <button className="primary" disabled={busy}>Index document</button></form></section>}
    <section className="panel form-panel"><h2>Indexed documents</h2><State error={documents.error}>{documents.data &&
      (documents.data.length ? <ul className="evidence-list">{documents.data.map(d => <li key={d.id}><strong>{d.title}</strong>
        <small>Version {d.version} · {d.scope}{d.effective_date && ' · Effective ' + d.effective_date}</small></li>)}</ul> :
        <p className="notice">No documents indexed yet.</p>)}</State></section></>
}

// The top-level component chooses between the sign-in screen and authenticated routes.
function App() {
  const [user,setUser] = useState<User>()
  const [loading,setLoading] = useState(Boolean(getToken()))
  useEffect(() => {
    const expire = () => setUser(undefined)
    window.addEventListener('session-expired', expire)
    if (getToken()) api.get<User>('/auth/me').then(response => setUser(response.data))
      .catch(() => clearToken()).finally(() => setLoading(false))
    return () => window.removeEventListener('session-expired', expire)
  }, [])
  if (loading) return <main className="login"><State/></main>
  if (!user) return <Login onLogin={setUser}/>
  const admin = user.roles.includes('ADMIN')
  return <Auth.Provider value={user}><Routes>
    <Route element={<Shell onLogout={() => {clearToken();setUser(undefined)}}/>}>
      <Route index element={admin ? <Dashboard/> : <Navigate to="/transactions" replace/>}/>
      <Route path="transactions" element={<Transactions/>}/>
      <Route path="transactions/:id" element={<TransactionDetails/>}/>
      {admin && <>
        <Route path="investigations" element={<Cases/>}/>
        <Route path="investigations/:id" element={<CaseDetails/>}/>
        <Route path="documents" element={<Documents/>}/>
        <Route path="audit" element={<Cases key="audit" audit/>}/>
      </>}
      <Route path="*" element={<Navigate to="/" replace/>}/>
    </Route></Routes></Auth.Provider>
}

createRoot(document.getElementById('root')!).render(<StrictMode><BrowserRouter><App/></BrowserRouter></StrictMode>)

// TECHNICAL OVERVIEW
//
// Responsibility
// Renders the FinGuard web application from sign-in
// through audit review.
//
// How the file fits into FinGuard
// React Router selects pages, hooks fetch API data, and
// the pages render dashboard charts, transaction and
// evidence views, and platform review actions with role-aware
// controls.
//
// Why the boundary exists
// FinGuard needs an interface for reviewing
// transactions, documents and investigations.
//
// Execution and data flow
// The React entry mounts the application, routes to
// overview, transactions, investigations and evidence,
// and renders charts and forms from API responses. React
// state handles login and page-specific requests.
//
// Design reasoning and trade-offs
// The UI expresses permissions and asynchronous
// progress, but backend authorization and state
// transitions remain authoritative. Use the shared API
// client to keep session handling consistent.
//
// First place to read
// The top-level component chooses between the sign-in
// screen and authenticated routes.
//
// Second place to read
// The investigation screens display persisted case state
// and expose authorized actions.
//
// Trace the caller and dependencies
// Start at the React component that owns the screen
// state, and follow the props and API calls it passes
// down.
//
// Check the contract before editing
// Check loading, empty, error and success states for any
// screen that reads a remote endpoint.
//
// Verify the behavior
// Server-side role checks and input validation still
// apply even if the screen hides an action or validates
// a form.
//
// Before extending the implementation
// Use an existing caller or test as a concrete example.
// Track where each value changes representation, where
// errors surface, and which component owns the resulting
// state.
//


// What this does: Renders the FinGuard web application from sign-in through audit review.
// How it works: React Router selects pages, hooks fetch API data, and the pages render owner scores, dashboard charts, evidence views, and platform review controls.

// Why this file is needed: FinGuard needs an interface for reviewing transactions, documents and investigations.

// Beginner explanation: This file builds the screens and connects page addresses to them. It shows the right actions for the signed-in user and asks the backend for data.
