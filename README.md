# FinGuard AI

FinGuard is a financial transaction monitoring and review workspace. It scores transactions with a Python-trained Isolation Forest running in Java ONNX Runtime, retrieves supporting policy and account evidence, and records decisions made by platform admins.

## How FinGuard works

```mermaid
flowchart TD
    manual["Manual entry in React or submission through the REST API"]
    pdf["Customer uploads a bank statement PDF"]
    draft["PDFBox extracts text and local Ollama drafts transaction rows"]
    confirm["Customer reviews and confirms the rows"]
    intake["Spring Boot validates the request and checks account ownership"]
    queue[("PostgreSQL commits the transaction and its scoring job together")]
    scorer["Java worker builds transaction features and scores with ONNX Runtime"]
    result[("PostgreSQL saves the score and risk label")]
    owner["Customer views scores in their workspace"]
    casejob["PostgreSQL job opens an investigation"]
    evidence["Investigation worker gathers prior activity and account links"]
    policies[("PostgreSQL + pgvector searches applicable policy passages")]
    chat["Optional investigator drafts findings and critic checks citations"]
    report["Case report with evidence for human review"]
    admin["Platform admin reviews the case and records a decision"]
    audit[("PostgreSQL saves the decision and audit history")]

    manual --> intake
    pdf --> draft --> confirm --> intake
    intake --> queue --> scorer --> result
    result --> owner
    result -->|High risk| casejob --> evidence
    policies -->|Configured policy scope| evidence
    evidence -->|Chat enabled| chat --> report
    evidence -->|Evidence-only mode| report
    report --> admin --> audit
```

Scoring runs in the background. The customer sees **Pending** until the score is ready. PostgreSQL also stores case creation jobs and retries, so the transaction and review workflow can run with a single database. See the [architecture notes](docs/architecture.md) for queue recovery and evidence selection.

## Quick start with Docker Compose

Install Docker with Compose v2. Create `.env` from `.env.example`, set local database and bootstrap credentials, and generate a Base64-encoded JWT signing key from at least 32 random bytes. For example, in PowerShell:

```powershell
Copy-Item .env.example .env
$key = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($key)
$rng.Dispose()
[Convert]::ToBase64String($key)
```

Put the generated key in `JWT_SECRET`. Set `DB_PASSWORD` and a bootstrap `ADMIN_PASSWORD` of at least 12 characters. The first build trains and validates the ONNX model. The retrieval service downloads its model weights on first startup.

```shell
docker compose up --build -d
docker compose ps
```

Open `http://localhost:5173` and sign in with the administrator credentials from `.env`. PostgreSQL with pgvector stores transactions, scores, cases, and background jobs. Flyway creates the schema at startup.

Check API health at `http://localhost:8081/actuator/health` and view structured backend logs with `docker compose logs backend`. To opt in to Prometheus and Grafana, set `GRAFANA_PASSWORD` and run `docker compose --profile monitoring up -d`. Their local ports are 9090 and 3000. Run `docker compose down` to stop the demo and preserve the database volume. If monitoring is active, use `docker compose --profile monitoring down`.

For hosted Investigator and Critic output set `CHAT_PROVIDER=openai`, `LLM_ALLOW_REMOTE=true`, `LLM_API_KEY`, and `LLM_MODEL` before starting the backend. Remote chat requires an HTTPS base URL. The default evidence-only mode gathers evidence and opens a manual review without chat. Set `INVESTIGATION_POLICY_SCOPE` to the exact policy scope approved for an investigation deployment. See [LLM security](docs/llm-security.md) for the model data contract and deployment controls. Remove the bootstrap password from subsequent runtime configuration after provisioning the administrator.

For native demos, see the [Windows launcher guide](docs/windows-launcher.md).

## Import a bank statement

1. Sign in to your workspace, open **Transactions**, and select **Upload statement**.
2. Upload an unlocked PDF with selectable text and select **Extract transactions**. Local Ollama uses `qwen2.5:3b` to draft the posting dates, amounts, currencies, debit or credit directions, descriptions, and references.
3. Check every row against the PDF and enter the full bank account number if it was masked or absent. Correct the draft and remove any unwanted rows.
4. Select **Import**. FinGuard matches the bank number within your workspace, skips already imported matching rows, and queues new transactions for anomaly scoring.

The upload accepts up to 8 MB, 12 pages, and 18,000 characters of extracted text. Scans require a text-based PDF export. For larger statements, split the PDF into smaller files. Share only the files you intend to import. The local model processes the extracted text in memory, and only the confirmed account number and transaction rows are saved. Each workspace stores bank numbers as 6–34 digit strings to retain leading zeros.

To keep new imports with an existing legacy account, open **Record transaction**, select the legacy account, enter its bank account number, and choose **Link bank number** before importing. Imports skip matches on date, amount, currency, direction, description, and reference. Manual entries and revised extraction values can require reconciliation.

For statement extraction, start Ollama on the host and pull the model with `ollama pull qwen2.5:3b`. Set `STATEMENT_OLLAMA_URL` to a container-reachable local Ollama address. The default Docker Desktop address is `http://host.docker.internal:11434`. The model name can be set with `STATEMENT_OLLAMA_MODEL`.

## Integrate with FinGuard

Import the OpenAPI 3.0 contract from `http://localhost:5173/api/openapi.json` while the project is running, or import the [OpenAPI JSON](backend/src/main/resources/static/api/openapi.json) file directly. A platform that supports HTTP and JSON can also call the endpoints without importing the contract.

1. Create a customer workspace with **Create a customer workspace** on the sign-in page or `POST /api/v1/auth/register` with an email and password. Send your integration user's email and password as JSON to `POST /api/v1/auth/login`. Send the returned `accessToken` as `Authorization: Bearer <accessToken>` on subsequent requests. Log in again when the token expires.
2. Retrieve your bank accounts with `GET /api/v1/accounts`, or send `bankAccountNumber` to `POST /api/v1/accounts` to create one for the signed-in owner.
3. Send the bank account number and transaction details to `POST /api/v1/transactions`. Existing integrations can continue to use `accountId`. Keep the returned `id` from the `201 Created` response. Its `Location` header points to the saved transaction.
4. Poll `GET /api/v1/transactions/{id}/anomaly` with backoff and a deadline. A `200` with `status: PENDING` means a result is still unavailable. `SCORED` includes the model score, risk classification, explanation, and scoring time. `VOIDED` means the transaction was voided before a result was saved. A `404` means the transaction is unavailable in this workspace.

Example submission body with a sample bank account number:

```json
{
  "bankAccountNumber": "000123456789",
  "transaction": {
    "amount": 450.25,
    "currency": "INR",
    "occurredAt": "2026-01-01T10:00:00Z",
    "location": "Mumbai"
  }
}
```

Customer owners can create accounts, submit transactions, and read scores in their workspace. Platform admins retain access to operational tools and case reviews. Existing auditor logins are disabled and historical case records retain their actor IDs. Submit from your platform's server and store credentials there. If a submission times out before returning a response, reconcile it before resending because each successful POST creates a new transaction.

For integrations outside this machine, use a reachable HTTPS deployment and import its `/api/openapi.json` URL. The Windows launcher binds locally. If using a reverse proxy, route `/api/` to FinGuard and leave the local demo credential panel disabled. An external browser app can call FinGuard through its own server.

## Try the workflow

1. Sign in as the bootstrap administrator. Open **Evidence library** and load the synthetic monitoring policy.
2. Open **Transactions**, create an account, and record a large transfer. Add a beneficiary account ID or location when you have that information.
3. Refresh **Investigations** after the worker processes the alert. Inspect the transaction, historical activity, evidence excerpts, and account connections.
4. As a platform admin, open **Review queue** and record a decision with a note. View the resulting history on the case.

Anomaly scores express model unusualness. The synthetic training set is designed to exercise the workflow, so its holdout results do not estimate real-world fraud detection accuracy.

## API

All paths below start with `/api/v1`. Use `Authorization: Bearer <accessToken>`. Access tokens expire after 15 minutes.

| Area | Endpoints |
| --- | --- |
| Auth | `POST /auth/login`, `POST /auth/register` (customer signup), `GET /auth/me` |
| Accounts | `GET /accounts`, `POST /accounts`, `PUT /accounts/{id}/bank-number` (owner-scoped), `GET /accounts/{id}/relationships` (admin), `POST /accounts/{id}/relationships` (admin), `GET /accounts/{id}/connected-transactions` (admin) |
| Statements | `POST /statements/preview` (multipart PDF), `POST /statements/import` (reviewed JSON) |
| Transactions | `POST /transactions` (owner-scoped), `GET /transactions`, `GET /transactions/account/{id}`, `GET /transactions/{id}`, `PUT /transactions/{id}` (admin), `DELETE /transactions/{id}` (admin), `GET /transactions/{id}/network` (admin), `GET /transactions/{id}/anomaly` |
| Scoring | `POST /anomaly/score` (admin), `GET /anomaly/results`, `GET /anomaly/results/{id}`, `GET /anomaly/model-info` |
| Evidence | `POST /documents` (admin, multipart), `POST /documents/demo` (admin), `GET /documents`, `GET /documents/{id}`, `GET /documents/{id}/pdf`, `POST /rag/search`, `POST /rag/ask` |
| Cases | `POST /investigations` (admin), `GET /investigations`, `GET /investigations/{id}`, `GET /investigations/{id}/report`, `POST /investigations/{id}/verify` (admin) |
| Audit | `GET /audit/pending`, `GET /audit/{id}/history`, `POST /audit/{id}/{approve,reject,escalate,request-evidence}` (admin) |
| Dashboard | `GET /dashboard` |

Account creation uses `{"ownerId":"<user UUID>"}`. Create a transaction with:

```json
{
  "accountId": "00000000-0000-0000-0000-000000000001",
  "transaction": {
    "amount": 450000.00,
    "currency": "INR",
    "occurredAt": "2025-01-01T10:30:00Z",
    "location": "Mumbai"
  }
}
```

The optional `beneficiaryId` references a second account within the customer workspace for owner submissions. To edit before scoring, send the inner `transaction` object. Delete marks a record as voided. The list supports zero-based `page` and `size`, inclusive `from`, `to`, `minAmount`, `maxAmount`, and `status`. The general list also supports `accountId`. Investigation and anomaly list endpoints use pages of 50. Audit decisions take `{"note":"…"}`. Document uploads take `file`, `title`, `version`, `scope`, and optional `sourceUrl` and `effectiveDate`. RAG queries take `query`, optional `limit`, `scope`, `asOf`, and retrieval `mode`. The ask endpoint returns an extract and its sources.

The transaction network response includes bounded relationships, linked transactions with any recorded risk, and `beneficiaryActivity` for the 30 days strictly before the transaction. Beneficiary activity includes recorded transfer count, distinct sender count, source-account transfer count, and the number of those transfers with an existing high-risk result. An absent beneficiary produces an empty activity object.

## Tests and evaluation

```shell
mvn -B -f backend/pom.xml verify
python -m pip install -r ml/requirements.txt
python -m pytest -q ml
python ml/train.py --output models
cd frontend
npm ci
npm run build
npx playwright install chromium
npm run test:e2e
```

Use Python 3.12 and Node 22 for these commands. Run `python scripts/demo.py` with the bootstrap credentials to seed a transaction history and an unusual transfer. Run Playwright against the active stack, with `ADMIN_EMAIL` and `ADMIN_PASSWORD` in the test environment. Set `FINGUARD_URL` when testing a different URL. Set `EXPECT_STATEMENT_OLLAMA=1` to include the PDF extraction test against local Ollama. The Compose integration job in GitHub Actions uses local-only credentials and a chat fixture to exercise citation rejection, semantic rejection, and bounded revision without calling an external provider.

Run `evaluate.cmd` with the native local PostgreSQL and Ollama stack active to regenerate the equal-alert anomaly benchmark, retrieval comparison, and grounding results. Vector retrieval is the app default. The benchmark also exercises explicit reranking. See the [evaluation guide](docs/evaluation.md).

In the saved fictional evaluation, the deployed ONNX forest reached **0.335 F1** versus **0.286** for the fixed rule at **71 alerts each**. Vector search ranked the correct policy page first on **7 of 8** answerable queries at **30 ms** mean latency. Reranking reached **8 of 8** at **185 ms**. The [saved results](docs/evaluation-results.json) include scored examples, per-query results, and model versions.

- `models/metadata.json` reports synthetic holdout precision, recall, F1, average precision, confusion matrices, rule baseline, and Python/ONNX parity.
- `python ml/benchmark_card.py path/to/creditcard.csv` evaluates the optional labelled card benchmark with separate training, validation, and test subsets. The dataset is supplied separately.
- `python scripts/evaluate_retrieval.py docs/retrieval-golden.jsonl` runs a single-policy retrieval smoke test. Set `FINGUARD_TOKEN` and load the demo policy first. The evaluation notes also include a fictional multi-document benchmark, a live Java parity evaluator and a labelled critic experiment.
- The optional public-source catalog lists RBI documents for manual ingestion after checking institutional scope and document version.

See the [roadmap audit](docs/roadmap-status.md), [architecture](docs/architecture.md), [evaluation results](docs/evaluation.md), and [source catalog](docs/evidence-sources.md).
