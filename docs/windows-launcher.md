# Native Windows demo

From the project directory, run `.\run.cmd`.

The launcher uses the Windows tools under `.runtime\tools`. It starts PostgreSQL with pgvector, Python vector retrieval, local Ollama with `qwen2.5:3b`, Spring Boot, and the React dashboard. PostgreSQL listens on port 55434. Runtime databases, logs, downloaded models, and caches live under `.runtime`. The application uses the ONNX artifact under `models`.

Open the dashboard at `http://127.0.0.1:5173`. The loopback-only login page displays the demo admin credentials, which are also stored in `.runtime\credentials.json`. API health is available at `http://127.0.0.1:8081/actuator/health`. Spring application log entries are JSON in `.runtime\logs\backend.log`.

Use `run.cmd status` to check services and `run.cmd stop` to stop them while preserving data. Stop the stack before changing chat modes.

- `run.cmd start -Chat fixture` uses the scripted interview demo provider.
- `run.cmd start -Chat none` runs investigations in evidence-only mode.
- `run.cmd start -Monitoring` also starts Prometheus on port 9090 and Grafana on port 3000. Both tools must be provisioned under `.runtime\tools`. Grafana uses the admin account and the `grafanaPassword` in the runtime credentials file.

Run `evaluate.cmd` against the default native stack to regenerate the [evaluation results](evaluation.md). The benchmark exercises all retrieval modes, including explicit reranking. Its first reranking request loads the cross-encoder.
