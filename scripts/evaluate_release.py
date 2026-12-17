"""Regenerate FinGuard evaluations on fictional data against the local stack."""
import csv
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from hashlib import sha256
import io
import json
from pathlib import Path
import os
import re
import subprocess
import sys
from urllib.request import Request, urlopen

import numpy as np
import onnxruntime as ort
import sklearn

from evaluate_retrieval import evaluate, seed_corpus

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "ml"))
from train import FEATURES, fit_baseline

DOCS = ROOT / "docs"
RUNTIME = ROOT / ".runtime"
API = "http://127.0.0.1:5173"
OLLAMA = "http://127.0.0.1:11435"
MODEL = "qwen2.5:3b"
SEED = 817
BUDGET = .06
START = datetime(2025, 1, 1, tzinfo=timezone.utc)


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def post(url, payload, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    with urlopen(Request(url, json.dumps(payload).encode(), headers), timeout=150) as response:
        return json.load(response)


def feature_replay(credentials):
    rng = np.random.default_rng(SEED)
    accounts, rows, labels = [], [], []
    for account in range(1, 33):
        created = START - timedelta(days=int(rng.integers(0, 500)))
        accounts.append((account, created.isoformat()))
    sequence = 0
    for day in range(120):
        for account in range(1, 33):
            profile = 300 + 140 * account
            abnormal = rng.random() < .06
            scenario = rng.choice(["context", "bursts", "spike"]) if abnormal else "ordinary"
            base_hour = int(rng.integers(8, 21))
            hour = 2 if scenario == "context" else base_hour
            count = 6 if scenario == "bursts" else (6 if rng.random() < .035 else 1)
            for minute in range(count):
                sequence += 1
                amount = profile * np.exp(rng.normal(0, .55))
                if scenario == "spike" or (not abnormal and rng.random() < .018):
                    amount *= rng.uniform(5, 12)
                beneficiary = int(rng.integers(100, 190)) if scenario == "context" else 100 + account % 3
                location = "OTHER" if scenario == "context" else "HOME"
                when = START + timedelta(days=day, hours=hour, minutes=minute)
                rows.append((sequence, account, f"{amount:.2f}", "INR", when.isoformat(), "RECORDED",
                             beneficiary, location, None))
                labels.append((day, bool(abnormal), str(scenario), when.isoformat(), account))

    # Replay the Java scorer's literal SQL against temporary PostgreSQL tables.
    source = (ROOT / "backend/src/main/java/com/finguard/monitoring/AnomalyService.java").read_text(encoding="utf-8")
    sql = re.search(r'db.queryForList\("""(.*?)"""', source, re.S).group(1)
    sql = sql.replace("select t.amount", "select t.id, t.amount", 1)
    tail = "where t.id=? for update of t"
    if sql.count(tail) != 1:
        raise ValueError("The serving query changed. Update the replay adapter.")
    sql = sql.replace(tail, "")
    query = io.StringIO()
    query.write("""create temp table accounts(id int primary key,created_at timestamptz);
create temp table transactions(id int primary key,account_id int,amount numeric(19,2),currency text,
 occurred_at timestamptz,status text,beneficiary_id int,location text,statement_direction text);
copy accounts from stdin with (format csv);
""")
    writer = csv.writer(query, lineterminator="\n")
    writer.writerows(accounts)
    query.write("\\.\ncopy transactions from stdin with (format csv);\n")
    writer.writerows(rows)
    query.write("\\.\ncreate index on transactions(account_id,occurred_at);\n")
    query.write(f"""copy (select id,amount,hour_utc,recent,average,age,new_beneficiary,location_change
        from ({sql}) features order by id) to stdout with (format csv);\n""")
    drivers = sorted((RUNTIME / "maven-repository/org/postgresql/postgresql").glob("*/*.jar"))
    if not drivers:
        raise RuntimeError("Start the local stack to provision the PostgreSQL JDBC driver.")
    result = subprocess.run([str(RUNTIME / "tools/jdk/bin/java.exe"), "-cp", str(drivers[-1]),
                             str(ROOT / "scripts/EvaluationReplay.java")],
                            input=query.getvalue(), text=True, capture_output=True, check=False,
                            env={**os.environ, "PGPASSWORD": credentials["databasePassword"]})
    if result.returncode:
        raise RuntimeError(result.stderr)
    matrix = np.loadtxt(io.StringIO(result.stdout), delimiter=",", dtype=np.float32)
    np.testing.assert_array_equal(matrix[:, 0], np.arange(1, len(labels) + 1))
    _, amount, hour, recent, average, age, new, location = matrix.T
    # Java divides the float-converted amount and historical average.
    features = np.column_stack((amount, hour, recent, average, amount / average, age, new, location))
    day = np.array([item[0] for item in labels])
    test = day >= 90
    budget_count = round(test.sum() * BUDGET)
    x = features[test]
    outcomes = np.array([item[1] for item in labels])[test]
    metadata = read(ROOT / "models/metadata.json")
    artifact = (ROOT / "models/anomaly.onnx").read_bytes()
    assert metadata["features"] == FEATURES and metadata["version"] == sha256(artifact).hexdigest()
    session = ort.InferenceSession(artifact, providers=["CPUExecutionProvider"])
    deployed = -session.run([metadata["output"]], {session.get_inputs()[0].name: x})[0].ravel()
    forest = fit_baseline(features[day < 70])
    valid = -forest.score_samples(features[(day >= 70) & (day < 90)])
    scores = {"rule": np.maximum(x[:, 4] / 5, x[:, 2] / 5), "deployed_onnx": deployed,
              "chronological_forest": -forest.score_samples(x)}
    report, flags = {}, {}
    for name, values in scores.items():
        order = np.argsort(-values, kind="stable")
        selected = order[:budget_count]
        flags[name] = np.isin(np.arange(len(x)), selected)
        tp = int(outcomes[selected].sum())
        precision, recall = tp / budget_count, tp / int(outcomes.sum())
        report[name] = dict(alerts=budget_count, true_positives=tp, precision=precision, recall=recall,
                            f1=2 * precision * recall / (precision + recall) if tp else 0,
                            holdout_rank_cutoff=float(values[selected[-1]]))
    examples = []
    for correct in (True, False):
        for rule in (True, False):
            indices = np.flatnonzero((outcomes == correct) & (flags["rule"] == rule) & (flags["deployed_onnx"] != rule))
            for i in indices[:3]:
                original = np.flatnonzero(test)[i]
                examples.append(dict(id=int(original + 1), timestamp=labels[original][3], account=labels[original][4],
                    scenario=labels[original][2], labelled_anomaly=correct, features=dict(zip(FEATURES, map(float, x[i]))),
                    scores={name: float(values[i]) for name, values in scores.items()},
                    alerted={name: bool(values[i]) for name, values in flags.items()}))
    return dict(seed=SEED, forest_seed=42, split={"start_utc": START.isoformat(), "train_days": [0, 69],
                "validation_days": [70, 89], "holdout_days": [90, 119]},
                rows=len(labels), holdout_rows=int(test.sum()), holdout_positives=int(outcomes.sum()),
                model_version=metadata["version"], deployed_threshold=metadata["threshold"], alert_budget=BUDGET,
                refit_validation_budget_cutoff=float(np.quantile(valid, 1 - BUDGET)),
                serving_sql_sha256=sha256(sql.encode()).hexdigest(),
                libraries={"sklearn": sklearn.__version__, "onnxruntime": ort.__version__}, methods=report, examples=examples)


def retrieval(token):
    corpus = read(DOCS / "evaluation-policy-corpus.json")
    cases = read(DOCS / "evaluation-policy-queries.json")
    seed_corpus(API, corpus, token)
    # Check scope and version before comparing similarity rankings.
    probe = dict(query="wire escalation", scope="Evaluation Retail", asOf="2025-12-01", limit=20, mode="vector")
    rows = post(API + "/api/v1/rag/search", probe, token)
    revisions = [row for row in rows if row["title"] == "Evaluation Wire Escalation"]
    assert revisions and {row["version"] for row in revisions} == {"2"}
    assert all(row["scope"] == probe["scope"] for row in rows)
    old = post(API + "/api/v1/rag/search", dict(probe, asOf="2025-03-01"), token)
    assert {row["version"] for row in old if row["title"] == "Evaluation Wire Escalation"} == {"1"}
    assert all(row["title"] != "Evaluation Undated Wire" for row in rows)
    keyword = dict(query="corporate treasury team", asOf=probe["asOf"], limit=3, mode="keyword")
    unrestricted = post(API + "/api/v1/rag/search", keyword, token)
    assert unrestricted and unrestricted[0]["title"] == "Evaluation Corporate Wire Escalation"
    assert post(API + "/api/v1/rag/search", dict(keyword, scope=probe["scope"]), token) == []
    return evaluate(API, cases, 3, token)


def chat(prompt, data):
    response = post(OLLAMA + "/v1/chat/completions", {
        "model": MODEL, "temperature": 0, "seed": SEED, "response_format": {"type": "json_object"},
        "messages": [{"role": "system", "content": prompt}, {"role": "user", "content": json.dumps(data)}],
    })
    try:
        return json.loads(response["choices"][0]["message"]["content"])
    except (ValueError, TypeError):
        return None


def grounding():
    prompt = (ROOT / "backend/src/main/resources/investigation-critic.txt").read_text(encoding="utf-8")
    challenges = read(DOCS / "evaluation-claims.json")

    def judge(claim, evidence):
        verdict = chat(prompt, {"summary": claim, "claims": [{"claim": claim, "sources": evidence}]})
        valid = isinstance(verdict, dict) and type(verdict.get("supported")) is bool and isinstance(verdict.get("reason"), str)
        return verdict["supported"] if valid else None

    def metrics(rows):
        supported = [row for row in rows if row["supported"]]
        unsupported = [row for row in rows if not row["supported"]]
        return {"cases": len(rows), "unsupported_cases": len(unsupported), "supported_cases": len(supported),
                "unsupported_passes": sum(row["critic"] is True for row in unsupported),
                "supported_rejections": sum(row["critic"] is not True for row in supported),
                "invalid_critic_verdicts": sum(row["critic"] is None for row in rows),
                "without_critic_unsupported_passes": len(unsupported), "without_critic_supported_rejections": 0}

    for row in challenges:
        row["critic"] = judge(row["claim"], row["evidence"])
    generated, invalid_drafts = [], 0
    for row in challenges:
        # Exact fields make generated outputs independently labelable from the cited facts.
        draft = chat("Act as the investigator. Answer the requested field from evidence alias TX. "
                     "Return JSON with value and citation. If insufficient, set value to null and cite TX.",
                     {"field": row["field"], "evidence": row["evidence"]})
        if not isinstance(draft, dict) or "value" not in draft or draft.get("citation") != "TX":
            invalid_drafts += 1
            continue
        facts = row["evidence"]["TX"]
        value = draft["value"]
        claim = (f"The evidence does not establish {row['field']}." if value is None else
                 f"The {row['field']} is {value}.")
        generated.append(dict(id=row["id"], claim=claim, value=value, supported=value == facts.get(row["field"]),
                              critic=judge(claim, row["evidence"])))
    with urlopen(OLLAMA + "/api/tags", timeout=10) as response:
        digest = next(item["digest"] for item in json.load(response)["models"] if item["name"] == MODEL)
    return {"model": MODEL, "model_digest": digest, "seed": SEED, "temperature": 0,
            "critic_prompt_sha256": sha256(prompt.encode()).hexdigest(), "challenge_metrics": metrics(challenges),
            "generated_metrics": metrics(generated), "invalid_investigator_drafts": invalid_drafts,
            "challenges": challenges, "generated": generated}


def main():
    credentials = read(RUNTIME / "credentials.json")
    token = post(API + "/api/v1/auth/login",
                 {"email": credentials["email"], "password": credentials["password"]})["accessToken"]
    with ThreadPoolExecutor(max_workers=3) as pool:
        anomaly_job = pool.submit(feature_replay, credentials)
        retrieval_job = pool.submit(retrieval, token)
        grounding_job = pool.submit(grounding)
        results = {"anomaly": anomaly_job.result(), "retrieval": retrieval_job.result(), "grounding": grounding_job.result()}
    results["provenance"] = {name: sha256((DOCS / name).read_bytes()).hexdigest() for name in
        ("evaluation-policy-corpus.json", "evaluation-policy-queries.json", "evaluation-claims.json")}
    output = DOCS / "evaluation-results.json"
    temporary = output.with_suffix(".tmp")
    temporary.write_text(json.dumps(results, indent=2) + "\n", encoding="utf-8")
    temporary.replace(output)
    print(output)


if __name__ == "__main__":
    main()
