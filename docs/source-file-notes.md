# Source file notes

Implementation and build files include a technical overview of at least 50 lines, a separate beginner explanation, and short comments next to relevant statements. Supporting configuration has concise file notes. Use this guide for files that require strict JSON syntax, migrations with recorded Flyway checksums, and text sent directly to the chat model.

| File | What this does | How it works |
| --- | --- | --- |
| [V1__foundation.sql](../backend/src/main/resources/db/migration/V1__foundation.sql) | Creates the core user, account and transaction schema. | Defines UUID keys, relationships and transaction constraints, with indexes for common account-history queries. |
| [V2__monitoring.sql](../backend/src/main/resources/db/migration/V2__monitoring.sql) | Adds scoring, events, evidence, relationships and investigations. | Enables pgvector and creates the corresponding tables, constraints and indexes. The schema links each score and case to its transaction. |
| [V3__transaction_context.sql](../backend/src/main/resources/db/migration/V3__transaction_context.sql) | Adds beneficiary and location context to recorded transfers. | Adds a beneficiary foreign key, disallows self-transfers and indexes beneficiary lookups by occurrence time. |
| [investigation-critic.txt](../backend/src/main/resources/investigation-critic.txt) | Supplies the critic model's instructions. | Tells the critic to evaluate claims against their cited sources, check the summary against the claims and flag unsupported conclusions. The worker and evaluation script load the same text. |
| [package.json](../frontend/package.json) | Defines the frontend dependencies and available npm commands. | Separates runtime libraries from build and test tooling, then connects development, build and browser tests to npm scripts. |
| [package-lock.json](../frontend/package-lock.json) | Records the resolved frontend dependency tree. | npm uses pinned package versions and integrity data to reproduce installations with `npm ci`. |
| [tsconfig.json](../frontend/tsconfig.json) | Defines TypeScript rules for the React source. | Uses strict checking, React JSX, ES2022 targets and bundler-style resolution. TypeScript checks types without producing the app bundle. |
| [settings.json](../.vscode/settings.json) | Supplies workspace settings for the editor. | VS Code and installed extensions read the checked-in settings when the workspace opens. |
| [finguard.json](../infrastructure/grafana/dashboards/finguard.json) | Defines the FinGuard operations dashboard. | Grafana provisions panels that query Prometheus for availability, API and worker latency, scoring activity, Kafka lag, chat token usage and runtime health. |
| [critic-golden.jsonl](critic-golden.jsonl) | Labels examples for the critic evaluation. | Each line contains a supported or unsupported example with a summary, claims and cited evidence. |
| [retrieval-golden.jsonl](retrieval-golden.jsonl) | Provides the single-policy retrieval smoke cases. | Each line pairs a query with expected evidence identified by policy title and page. |
| [retrieval-benchmark.jsonl](retrieval-benchmark.jsonl) | Defines labelled queries for the multi-document benchmark. | Query records supply scope and date filters and expected title, version and page combinations for ranking measurements. |
| [retrieval-benchmark-corpus.json](retrieval-benchmark-corpus.json) | Provides the fictional policy texts for the benchmark. | The evaluator turns the text and version metadata into PDFs and uploads them through the normal ingestion endpoint. |
| [metadata.json](../models/metadata.json) | Records the generated ONNX model contract and evaluation results. | Training writes the feature order, threshold, output name, digest and metrics. The Java scorer verifies the contract and uses the threshold. |
| [anomaly.onnx](../models/anomaly.onnx) | Contains the generated binary anomaly model. | The ONNX graph runs the fitted preprocessing and Isolation Forest operations on the application feature array. |

## Beginner explanations

| File | Why it is needed | Beginner explanation |
| --- | --- | --- |
| `V1__foundation.sql` | The app needs permanent storage for its core records. | This is the first database setup recipe. It creates the places where users, accounts and payments are saved and connects those records with IDs. |
| `V2__monitoring.sql` | Scoring, investigation and evidence need their own permanent records. | This recipe adds places for risk scores, messages waiting to be sent, policy passages and case history. It also enables the database to search lists of numbers called vectors. |
| `V3__transaction_context.sql` | Investigators need payment destination and location details. | This recipe adds those details to payment records. It also gives the database a faster way to look up transfers to the same recipient. |
| `investigation-critic.txt` | The critic and its evaluator need the same review instructions. | The app gives this text to the model when asking it to check whether an investigation's sources support its claims. |
| `frontend/package.json` | npm needs a list of frontend libraries and commands. | This file tells npm what tools and libraries the website uses, and what to do when you ask it to build or test the website. |
| `frontend/package-lock.json` | Installs need to reproduce the same versions, including libraries used by other libraries. | Think of this file as a record of the exact package versions npm picked. It helps two machines install the same set of files. |
| `frontend/tsconfig.json` | The React code needs consistent TypeScript checks. | The settings tell TypeScript which files to check and what language and React rules to apply. |
| `.vscode/settings.json` | The editor needs workspace defaults. | VS Code reads these preferences when you open the folder. They configure the editor environment and its extensions. |
| `infrastructure/grafana/dashboards/finguard.json` | Monitoring needs a reusable set of charts and queries. | This file tells Grafana which charts to show and which numbers to ask Prometheus for. |
| `critic-golden.jsonl` | Tests need examples with known correct verdicts. | Each line is one practice case with a label showing whether the supplied evidence supports the claim. The evaluator compares the model's answer with that label. |
| `retrieval-golden.jsonl` | A small fixture catches obvious search regressions. | Each line asks a question and names the policy page search should find. |
| `retrieval-benchmark.jsonl` | Search modes need a shared set of more varied queries. | Each line gives a question, optional filters and the expected passages so different search modes can be compared fairly. |
| `retrieval-benchmark-corpus.json` | The benchmark needs a fixed collection of fictional policies. | The evaluation script turns these practice policy texts into PDFs and sends them through normal document upload. |
| `models/metadata.json` | The Java app needs to know which input values the exported model expects. | Training writes a description of the model, including input order and the score cutoff. The Java service checks it before loading the model. |
| `models/anomaly.onnx` | The Java service needs the fitted model for local scoring. | This is a machine-readable model file. The app gives it a short list of transaction values and gets an anomaly score back. |

Tooling installed by the editor, including the modernization hooks under `.github/modernize`, is managed by that tooling. The application's source files and GitHub Actions workflow are covered by the inline notes.

## Technical walkthrough from request to audit

### Startup and request routing

- `run.cmd` forwards its arguments to the PowerShell launcher.
- The launcher chooses the database and chat profiles, then starts and checks the services.
- Compose describes the same service boundaries for container deployments.
- Vite compiles and serves the frontend during development.
- nginx serves the built frontend in its container and forwards API requests.
- React opens the screen matching the browser route.
- The shared API client attaches the access token when sending protected requests.
- Spring Security verifies the token and matches its authorities to endpoint rules.
- Roles in the UI help users find their actions. The backend still authorizes every request.
- Controllers translate HTTP input into typed values before calling services.
- Validation failures and write conflicts are converted into client-facing problem responses.

### Persistence and event delivery

- Spring uses Hikari to provide database connections to persistence code.
- Flyway applies recorded migrations before Hibernate validates entity mappings.
- V1 defines user, account and transaction records with durable keys and relationships.
- V2 enables pgvector and adds the event outbox, anomaly results, evidence and investigations.
- V3 adds beneficiary and location fields used in scoring and graph retrieval.
- A submitted payment and its outbox event are committed together in PostgreSQL.
- A scheduled publisher selects pending rows and sends events to Kafka.
- A broker acknowledgment precedes the database mark that the event was published.
- An acknowledgment followed by a database failure can still cause a repeated delivery.
- Consumers therefore deduplicate the database effects they create.
- A Kafka record key controls ordering within its assigned partition.
- Investigation scheduling has its own consumer group so it can progress independently of scoring.

### Feature computation and inference

- The scoring service locks the target transaction row before deciding whether to score it.
- An existing result is returned without generating a second anomaly record.
- A voided transfer without a result is skipped.
- The amount, UTC hour and account age come from the transaction and account records.
- Velocity is calculated from qualifying earlier transfers within one hour.
- Historical amount comparisons use the same currency over the prior 90 days.
- The beneficiary and location flags compare the transaction with earlier records.
- The Java model contract lists the eight input values in training order.
- The training pipeline exports its preprocessing and estimator together as ONNX.
- Startup verifies the model digest and feature contract before creating the runtime session.
- Scoring stores the model version and feature values alongside the result.
- A high-risk result records another outbox event so the case scheduler can pick it up.

### Evidence retrieval and investigation

- PDF ingestion extracts text separately for each page and keeps the source page number.
- Document and chunk metadata preserve policy version, creation provenance and retrieval scope.
- The Python embedding endpoint turns passage text into vectors.
- PostgreSQL stores and compares those vectors through pgvector.
- PostgreSQL full-text search provides a separate lexical ranking.
- Reciprocal rank fusion combines vector and lexical positions without comparing their raw scores.
- An optional cross-encoder grades the selected candidates together with their query.
- Investigation lookup can filter policy passages by effective date and configured scope.
- Graph queries retrieve bounded relationship and beneficiary activity.
- The case store claims durable work using a lease and checks ownership on subsequent writes.
- The worker prepares a smaller, redacted view of selected evidence for the chat model.
- Short evidence aliases let generated citations be checked against the supplied facts.
- The critic compares the meaning of claims with their supporting evidence.
- A deterministic citation check and a semantic support check answer different questions.
- Drafting and verification use a bounded revision loop.
- Evidence-only mode can prepare a manual review when no chat provider is configured.
- The final decision remains with the authorized auditor.

### Audit and verification

- The case store writes a valid status transition and its audit history together.
- UI views read the recorded state and evidence independently of model invocation.
- Test doubles reproduce provider decisions and failures for browser integration tests.
- Scoring evaluation compares model outputs and uses a separate rule baseline.
- Retrieval evaluation compares ranked results with labelled passages.
- Critic evaluation compares decisions and parseability against labelled examples.
- Prometheus scrapes backend metrics and Grafana visualizes the configured queries.
- Service health checks and queue metrics help distinguish startup issues from processing delays.
