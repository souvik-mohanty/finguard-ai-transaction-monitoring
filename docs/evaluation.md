# Evaluation

## Reproduce the release evaluation

With the native local PostgreSQL and Ollama stack running (`run.cmd start -LocalDatabase`), run `evaluate.cmd`. The evaluation writes [evaluation-results.json](evaluation-results.json) with per-run metrics, scored examples, corpus and prompt hashes, the ONNX artifact hash and threshold, and the local Ollama model digest. It uses session-local PostgreSQL tables for anomaly replay and uploads fictional PDFs to dedicated evaluation scopes. The saved latency measurements are from a single local run with the three evaluation stages running concurrently.

### Anomaly replay at equal alert volume

The fictional payment stream covers 120 UTC days from January 1, 2025 and 32 accounts. Seed 817 drives event generation. The first 70 days train the benchmark-only forest, the following 20 days are validation, and the final 30 days are the holdout. The forest uses seed 42. Labels come from the generator's context-change, burst, and amount-spike scenarios. The fixture also includes legitimate spikes and bursts. It is synthetic and its results depend on the scenario mix.

PostgreSQL executes the feature query taken from the Java scorer. The replay preserves the eight-feature order and Java float conversion. The history joins use strictly earlier transaction times, and the fixture assumes chronological availability without late arrivals. The score comparison uses a 6% alert budget with stable tie-breaking. The resulting holdout rank cutoffs describe the comparison. The saved artifact's operational threshold remains unchanged.

| Model | Alerts | True positives | Precision | Recall | F1 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Amount-ratio or hourly-velocity rule | 71 | 29 | 0.408 | 0.220 | 0.286 |
| Deployed Isolation Forest ONNX | 71 | 34 | 0.479 | 0.258 | 0.335 |
| Isolation Forest fitted on the chronological training block | 71 | 37 | 0.521 | 0.280 | 0.365 |

The holdout contains 1,190 rows and 132 labelled positives. The deployed forest alerted on context-change case 3656, while the rule alerted on burst case 3971. Each missed the other case at this budget. The rule also alerted on ordinary case 3686, and the deployed forest alerted on ordinary case 3698. Their feature values and raw scores are in the JSON. Use the rule as an interpretable baseline and for deterministic policy thresholds. For model selection, gather adjudicated transactions and confirm the precision and recall trade-off at the review team's alert capacity across time and customer segments.

### Retrieval and policy replay

The [fictional corpus](evaluation-policy-corpus.json) and [labelled queries](evaluation-policy-queries.json) cover paraphrases, near-duplicate policies, newer versions, conflicting scopes and three unanswerable queries. Labels specify the document, version and page. The live search uses MiniLM L6 embeddings and an MS MARCO MiniLM L6 cross-encoder. Recall and reciprocal rank use the eight answerable queries. Empty results are measured separately on the three unanswerable queries.

| Mode | Recall@3 | MRR@3 | Correct policy page first | Unanswerable queries returning empty | Mean latency |
| --- | ---: | ---: | ---: | ---: | ---: |
| Keyword | 0.500 | 0.500 | 4/8 | 3/3 | 13 ms |
| Vector | 1.000 | 0.938 | 7/8 | 2/3 | 30 ms |
| Hybrid | 1.000 | 0.938 | 7/8 | 2/3 | 38 ms |
| Rerank | 1.000 | 1.000 | 8/8 | 2/3 | 185 ms |

The benchmark asserts that the strongest corporate keyword match disappears under retail scope, that replay on either side of a revision selects the corresponding version, and that an undated document is excluded. Investigations require a configured exact policy scope to attach policy evidence. Within that scope, the effective date must be on or before the UTC transaction date. The latest eligible date wins per title and scope, with version text breaking same-day ties. Undated documents remain in the evidence library for catalog access. A title change starts a distinct policy family.

Investigation graph traversal uses the subject's occurrence instant. Transfer links require strictly earlier event times. Explicit links require a strictly earlier record timestamp. Legacy links without a known timestamp remain available in the current graph. Restoring the historical database state, including later corrections or late-arriving imports, would require versioned facts with both event and recorded times.

### Grounding comparison

The [labelled claims](evaluation-claims.json) use valid evidence aliases, paired wrong amounts, dates and accounts, and missing facts. The investigator-only challenge baseline passes all structurally cited claims. The critic evaluates the same claims using the application's critic prompt. A separate field-level investigator exercise generates outputs using the same source facts, labels values against those facts, and compares drafts with the critic's decisions.

| Challenge-set outcome | Without semantic critic | With semantic critic |
| --- | ---: | ---: |
| Unsupported claims passed | 8/8 | 1/8 |
| Supported claims rejected | 0/5 | 0/5 |

See the JSON for individual verdicts, generated field-level results and invalid drafts. This tests a narrow, automatically adjudicated generation task alongside the curated challenge set. Full production report faithfulness still requires broader labels and report-level evaluation.

## Earlier baseline evaluations

The default artifact was evaluated on 3,000 independently generated synthetic records, including 112 labelled anomalies. Training, validation, and test use separate seeds. The Isolation Forest threshold was selected on the validation seed.

| Model | Precision | Recall | F1 | Average precision |
| --- | ---: | ---: | ---: | ---: |
| Isolation Forest | 0.955 | 0.938 | 0.946 | 0.994 |
| Fixed amount-ratio or velocity rule | 0.941 | 0.991 | 0.965 | 0.999 |

The synthetic generator directly increases amount ratio and velocity for labelled anomalies, which favors the rule baseline. The exported ONNX model's maximum absolute score difference from scikit-learn was approximately 2.03 × 10⁻⁷ across the holdout. The application stores the model artifact hash and feature values with each scored transaction.

## Public credit card benchmark

The labelled card benchmark includes 284,807 records and 492 positive labels. Its stratified holdout contains 56,962 records with 98 positive labels. This experiment uses the published transformed features, which differ from the deployed model's transaction features. [ULB Credit Card Fraud Detection dataset](https://www.kaggle.com/datasets/mlg-ulb/creditcardfraud)

| Model | Precision | Recall | F1 | Average precision |
| --- | ---: | ---: | ---: | ---: |
| Isolation Forest | 0.1739 | 0.2449 | 0.2034 | 0.0883 |
| Fixed amount rule | 0.0034 | 0.0204 | 0.0059 | 0.0019 |

## Evidence and investigation

### Java inference against the Python reference

Six persisted scores from the Windows stack were compared with scikit-learn scores on the exact same stored eight-feature snapshots. The maximum absolute difference was **9.58e-08** and all six risk labels agreed. This checks the Java runtime, artifact and score direction on a small sample. The exported-model holdout above covers a larger sample through Python ONNX Runtime.

```shell
python scripts/evaluate_java_inference.py <normal-transaction-uuid> <high-risk-transaction-uuid>
```

Set `FINGUARD_TOKEN` and use transaction scores from the current default synthetic artifact. The evaluator uses the pinned ML dependencies and verifies the stored model version.

### Retrieval ranking

The original [single-policy smoke set](retrieval-golden.jsonl) checks known passages. A separate [benchmark corpus](retrieval-benchmark-corpus.json) has nine fictional policy versions. Its [ten labelled queries](retrieval-benchmark.jsonl) include paraphrases, unrelated policy topics, and a newer policy revision outside the query's effective date.

| Retrieval mode | Recall@3 | MRR@3 | Mean request time |
| --- | ---: | ---: | ---: |
| Keyword | 0.000 | 0.000 | 23.0 ms |
| Vector | 1.000 | 0.950 | 34.3 ms |
| Hybrid | 1.000 | 0.950 | 27.3 ms |
| Cross-encoder rerank | 1.000 | 0.950 | 103.7 ms |

This was one serial run on the Windows stack. The fixture uses natural-language queries that are mostly paraphrases. The current full-text query requires lexical matches across terms, which helps explain the keyword result. Vector and hybrid tied, and reranking added time with no ranking gain on these queries. The corpus is too small to choose a production search strategy or to estimate typical latency.

```shell
python scripts/evaluate_retrieval.py docs/retrieval-benchmark.jsonl --corpus docs/retrieval-benchmark-corpus.json --k 3
```

Run against a local evaluation instance with an administrator's `FINGUARD_TOKEN`. The optional corpus argument uploads fictional PDFs under a benchmark scope. It uses the real ingestion and search APIs and supports reusing an already seeded corpus.

### Critic evaluation

The [labelled critic examples](critic-golden.jsonl) exercise numerical errors, negation, policy scope, and summary support. On one local Ollama `qwen2.5:3b` run at temperature 0, **8/8** responses had parseable verdicts, **3/3** supported claims were accepted, and **5/5** unsupported claims were rejected. The accept-all comparison rejects zero unsupported claims by definition. The script tests the semantic critic prompt with fictional evidence through the provider API. It bypasses the investigator and Spring AI's structured-output path, which are tested separately by Playwright with the scripted chat fixture.

```shell
python scripts/evaluate_critic.py --url http://127.0.0.1:11435 --model qwen2.5:3b
```

These examples are too few to estimate the live model's error rate on new policies or real investigations. The fixture run is also separate from the Java citation validator, which rejects missing or unknown evidence IDs before semantic review.

The citation tests check that every finding cites at least one retrieved evidence ID. A configured Critic also checks semantic support. Compare reports and critic verdicts using a curated set of supported and unsupported claims for the specific chat model you deploy.
