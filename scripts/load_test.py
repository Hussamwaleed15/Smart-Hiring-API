"""Bounded load test for the isolated Smart Hiring stack (synthetic data only, standard library only).

python scripts/load_test.py BASE N [--job ID] [--keep] [--verify-only] [--out FILE]

Phase A  bulk ingestion: N applications through route 8 in batches of 100, 4 concurrent clients
         (~1% duplicate replays and ~0.5% invalid rows are included on purpose).
Phase B  single-application latency: up to 200 route-6 requests paced at ~12 req/s (the API rate-limits route 6
         at 20 req/s per IP; 429s are counted, not hidden).
Phase C  waits until every accepted application is scored and measures scoring throughput and queue lag.
Phase D  consistency: job counters, leaderboard totals, analytics funnel and route-10 total must agree.
Only the test job is created and (unless --keep) deleted at the end.
"""
import json
import statistics
import sys
import threading
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor

args = [a for a in sys.argv[1:] if not a.startswith("--")]
BASE = (args[0] if args else "http://127.0.0.1:8001").rstrip("/") + "/api/v1"
N = int(args[1]) if len(args) > 1 else 100
flags = sys.argv[1:]
JOB = int(flags[flags.index("--job") + 1]) if "--job" in flags else 880000 + int(time.time()) % 10000
OUT = flags[flags.index("--out") + 1] if "--out" in flags else f"load-{N}.json"
RUN = f"lt{int(time.time()) % 100000}"


def call(method, path, body=None, timeout=60):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method,
                                 headers={"Content-Type": "application/json", "Accept": "application/json"})
    t0 = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            payload = r.read()
            return r.status, (json.loads(payload) if payload else {}), time.perf_counter() - t0
    except urllib.error.HTTPError as e:
        raw = e.read()
        try:
            return e.code, json.loads(raw or b"{}"), time.perf_counter() - t0
        except ValueError:
            return e.code, {}, time.perf_counter() - t0
    except Exception as e:  # noqa: BLE001
        return 0, {"error": str(e)}, time.perf_counter() - t0


def pct(values, p):
    if not values:
        return None
    s = sorted(values)
    k = max(0, min(len(s) - 1, int(round(p / 100 * (len(s) - 1)))))
    return round(s[k] * 1000, 1)


def app(i):
    skills = ["java", "kafka", "redis", "docker", "python"][: 1 + i % 5]
    return {"application_id": f"{RUN}-{JOB}-{i:06d}",
            "candidate": {"name": f"Load Candidate {i}", "email": f"{RUN}.{i}@example.test"},
            "cv_text": f"Engineer with {i % 12} years experience in {' '.join(skills)}",
            "skills": skills, "years_experience": i % 12, "education": "BACHELOR"}


def verify(expected_accepted, report):
    _, job, _ = call("GET", f"/jobs/{JOB}")
    _, lb, _ = call("GET", f"/jobs/{JOB}/leaderboard?limit=1")
    _, st, _ = call("GET", f"/jobs/{JOB}/stats")
    _, a10, _ = call("GET", f"/jobs/{JOB}/applications?limit=1")
    _, feed, _ = call("GET", f"/jobs/{JOB}/changes?after_seq=0&limit=10000")
    c = job.get("counters", {})
    seqs = [x.get("seq") for x in feed.get("changes", [])]
    checks = {
        "job.received == accepted": (c.get("received"), expected_accepted),
        "job.scored == accepted": (c.get("scored"), expected_accepted),
        "leaderboard ranked + knocked_out == scored": (
            (lb.get("total_ranked", 0) + c.get("knocked_out", 0)), c.get("scored")),
        "stats.funnel.scored == accepted": (st.get("funnel", {}).get("scored"), expected_accepted),
        "histogram sum == scored": (sum(st.get("score_histogram", {}).values()), expected_accepted),
        "route 10 total == accepted": (a10.get("total"), expected_accepted),
        "feed seq strictly increasing": (seqs == sorted(set(seqs)), True),
    }
    report["consistency"] = {k: {"actual": a, "expected": e, "ok": a == e} for k, (a, e) in checks.items()}
    return all(v["ok"] for v in report["consistency"].values())


def main():
    report = {"target": BASE, "job_id": JOB, "n": N, "started": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
    if "--verify-only" in flags:
        expected = int(flags[flags.index("--expected") + 1])
        ok = verify(expected, report)
        print(json.dumps(report, indent=2))
        return 0 if ok else 1

    s, b, _ = call("POST", "/jobs", {
        "job_id": JOB, "title": f"Load test {N}", "description": "java kafka redis docker python engineer",
        "required_skills": [{"name": "java", "weight": 5, "must_have": True}, {"name": "kafka", "weight": 3}],
        "nice_to_have_skills": ["redis", "docker"], "min_years_experience": 3, "min_education": "BACHELOR",
        "weights": {"skills": 0.5, "experience": 0.2, "education": 0.1, "text_similarity": 0.2},
        "top_n": 10, "blind_review": False})
    if s != 201:
        print("could not create job", s, b)
        return 2
    _, before, _ = call("GET", "/stats")

    # ---- Phase A: bulk
    batches = []
    for start in range(0, N, 100):
        rows = [app(i) for i in range(start, min(N, start + 100))]
        if start > 0 and len(rows) > 2:
            rows.append(app(start - 1))  # duplicate replay (idempotent)
            rows.append({"application_id": f"{RUN}-bad-{start}", "candidate": {"name": "x", "email": "bad"}, "cv_text": "x"})
        batches.append(rows)
    lat, accepted, dups, rejected, errors = [], 0, 0, 0, 0
    lock = threading.Lock()
    t0 = time.perf_counter()

    def send(rows):
        nonlocal accepted, dups, rejected, errors
        st, body, dt = call("POST", f"/jobs/{JOB}/applications/batch", {"applications": rows}, timeout=120)
        with lock:
            lat.append(dt)
            if st == 202:
                accepted += body.get("accepted", 0)
                dups += body.get("duplicates", 0)
                rejected += body.get("rejected", 0)
            else:
                errors += 1

    with ThreadPoolExecutor(max_workers=4) as pool:
        list(pool.map(send, batches))
    bulk_secs = time.perf_counter() - t0
    report["bulk"] = {"requests": len(batches), "seconds": round(bulk_secs, 2),
                      "applications_per_sec": round(N / bulk_secs, 1) if bulk_secs else None,
                      "accepted": accepted, "duplicates": dups, "rejected": rejected, "request_errors": errors,
                      "latency_ms": {"p50": pct(lat, 50), "p95": pct(lat, 95), "p99": pct(lat, 99), "max": pct(lat, 100)}}
    print("bulk", report["bulk"])

    # ---- Phase B: single latency (paced)
    singles = min(200, max(20, N // 10))
    slat, codes = [], {}
    for i in range(singles):
        st, _, dt = call("POST", f"/jobs/{JOB}/applications", app(10_000_000 + i))
        slat.append(dt)
        codes[str(st)] = codes.get(str(st), 0) + 1
        if st == 202:
            accepted += 1
        time.sleep(max(0, 1 / 12 - dt))
    report["single"] = {"requests": singles, "status_codes": codes,
                        "latency_ms": {"p50": pct(slat, 50), "p95": pct(slat, 95), "p99": pct(slat, 99), "max": pct(slat, 100)}}
    print("single", report["single"])

    # ---- Phase C: drain
    lag_samples, t_drain = [], time.perf_counter()
    deadline = time.time() + max(120, N / 20)
    scored = 0
    while time.time() < deadline:
        _, job, _ = call("GET", f"/jobs/{JOB}")
        _, stats, _ = call("GET", "/stats")
        scored = job.get("counters", {}).get("scored", 0)
        lag_samples.append(stats.get("queue_lag"))
        if scored >= accepted:
            break
        time.sleep(1)
    drain = time.perf_counter() - t0
    report["scoring"] = {"accepted": accepted, "scored": scored,
                         "seconds_from_first_request_to_all_scored": round(drain, 2),
                         "end_to_end_applications_per_sec": round(scored / drain, 1) if drain else None,
                         "max_queue_lag_seen": max([x for x in lag_samples if isinstance(x, int)] or [0]),
                         "drain_wait_seconds": round(time.perf_counter() - t_drain, 2)}
    print("scoring", report["scoring"])

    ok = verify(accepted, report)
    _, after, _ = call("GET", "/stats")
    report["global_stats_before"], report["global_stats_after"] = before, after
    report["all_consistent"] = ok
    print("consistency", json.dumps(report["consistency"], indent=1))
    if "--keep" not in flags:
        call("DELETE", f"/jobs/{JOB}", timeout=120)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(report, f, indent=2)
    print("written", OUT)
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
