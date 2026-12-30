"""Run four HTTP submissions and check the provisioned dashboard against live data."""

import json
import math
import time
import uuid
from collections import Counter
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

APP = "http://127.0.0.1:18089"
GRAFANA = "http://127.0.0.1:3000/api"
PROXY = GRAFANA + "/datasources/proxy/uid/"
DELTAS = {"Submissions": 4, "Executions": 2, "Replays": 1, "Conflicts": 1, "Failures": 1}
OUTCOMES = {"success", "replay", "conflict", "validation"}


def check(condition, message):
    if not condition:
        raise AssertionError(message)


def get(url):
    with urlopen(Request(url, headers={"Accept": "application/json"}), timeout=5) as response:
        return json.load(response)


def wait_for(description, action):
    deadline = time.monotonic() + 120
    while True:
        try:
            return action()
        except (URLError, OSError, AssertionError, ValueError) as error:
            if time.monotonic() >= deadline:
                raise RuntimeError(f"Timed out waiting for {description}: {error}") from error
            time.sleep(2)


def query(expression):
    result = get(PROXY + "prometheus/api/v1/query?" + urlencode({"query": expression}))
    return {item["metric"].get("outcome", "total"): float(item["value"][1])
            for item in result["data"]["result"]}


def dashboard():
    check(query('sum(up{job="command-kit"})').get("total") == 1, "Prometheus target is down")
    panels = get(GRAFANA + "/dashboards/uid/command-kit")["dashboard"]["panels"]
    return {panel["title"]: panel["targets"][0] for panel in panels if panel.get("targets")}


def trace_ids(targets):
    search = next(target for target in targets.values() if target.get("tableType") == "traces")
    params = urlencode({"q": search["query"], "limit": search["limit"]})
    return {trace["traceID"] for trace in get(PROXY + "tempo/api/search?" + params).get("traces", [])}


def submit(name, key, expected_status):
    data = {"type": "CreateUser", "data": {"name": name}, "idempotencyId": key}
    request = Request(APP + "/api/commands", json.dumps(data).encode(), {"Content-Type": "application/json"})
    try:
        response = urlopen(request, timeout=15)
    except HTTPError as error:
        response = error
    with response:
        check(response.status == expected_status, f"Expected HTTP {expected_status}, got {response.status}")
        return response.headers, response.read()


def verify_metrics(targets, before, private):
    results = {title: query(target["expr"]) for title, target in targets.items() if "expr" in target}
    for title, delta in DELTAS.items():
        check(results[title].get("total") == before[title] + delta, f"Unexpected count for {title}")
    for title in ("Mean latency", "Mean gateway latency by outcome"):
        check(results[title] and all(math.isfinite(v) and v > 0 for v in results[title].values()),
              f"Missing duration for {title}")
    for title in ("Submissions by outcome", "Mean gateway latency by outcome"):
        check(OUTCOMES <= results[title].keys(), f"Missing outcomes for {title}")
    labels = get(PROXY + "prometheus/api/v1/series?" + urlencode({"match[]": '{__name__=~"commandkit_.+"}'}))
    check(labels["data"], "Missing Command Kit metric labels")
    check(not any(value in json.dumps(labels) for value in private), "Private data in metric labels")


def verify_traces(targets, previous, private):
    ids = trace_ids(targets) - previous
    check(len(ids) == 4, f"Expected four new traces, received {len(ids)}")
    observed = {}
    for trace_id in ids:
        trace = get(PROXY + "tempo/api/traces/" + trace_id)
        check(not any(value in json.dumps(trace) for value in private), "Private data in trace")
        spans = [span for batch in trace["batches"] for scope in batch["scopeSpans"]
                 for span in scope["spans"] if span["name"].startswith("commandkit.")]
        submissions = [span for span in spans if span["name"] == "commandkit.submission"]
        check(len(submissions) == 1, "Expected a single gateway submission per request")
        submission = submissions[0]
        outcome = next(a["value"]["stringValue"] for a in submission["attributes"] if a["key"] == "outcome")
        failed = submission.get("status", {}).get("code") == "STATUS_CODE_ERROR"
        check(failed == (outcome in ("conflict", "validation")), f"Unexpected trace status for {outcome}")
        expected = ["commandkit.submission"]
        if outcome in ("success", "validation"):
            expected.extend(["commandkit.execution", "commandkit.validation"])
        check(Counter(span["name"] for span in spans) == Counter(expected), f"Unexpected spans for {outcome}")
        observed[outcome] = trace_id
    check(observed.keys() == OUTCOMES, "Unexpected submission outcomes in Tempo")
    return observed


def main():
    targets = wait_for("Grafana and Prometheus", dashboard)
    previous = wait_for("Tempo", lambda: trace_ids(targets))
    before = {title: query(targets[title]["expr"])["total"] for title in DELTAS}
    key, other = str(uuid.uuid4()), str(uuid.uuid4())
    name = "Demo-" + uuid.uuid4().hex[:12]
    private = (name, key, other)

    first, body = submit(name, key, 200)
    retry, repeated = submit(name, key, 200)
    check(first.get("Command-Id") and retry.get("Command-Id") == first["Command-Id"], "Receipt changed")
    check(repeated == body and retry.get("Idempotency-Replayed") == "true", "Expected a stored result")
    submit(name + "-changed", key, 409)
    submit("", other, 400)
    check(sum(user["name"] == name for user in get(APP + "/api/users")) == 1, "Expected one new user")

    wait_for("dashboard metrics", lambda: verify_metrics(targets, before, private))
    traces = wait_for("exported traces", lambda: verify_traces(targets, previous, private))
    print("Verified 4 submissions, 2 executions, 1 replay, 1 conflict and 1 validation failure.")
    for outcome, trace_id in sorted(traces.items()):
        print(outcome, trace_id)


if __name__ == "__main__":
    main()
