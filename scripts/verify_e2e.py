import json
import sys
import time
import urllib.error
import urllib.request

BASE = sys.argv[1].rstrip("/") if len(sys.argv) > 1 else "http://localhost:8000"
JOB_ID = int(time.time())


def request(method, path, body=None, headers=None):
    url = BASE + path
    hdrs = {"Accept": "application/json"}
    data = None
    if body is not None:
        data = json.dumps(body).encode("utf-8")
        hdrs["Content-Type"] = "application/json"
    if headers:
        hdrs.update(headers)
    req = urllib.request.Request(url, data=data, headers=hdrs, method=method)
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, raw
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8")


def assert_status(name, expected, actual, raw):
    if actual != expected:
        raise AssertionError(f"{name}: expected {expected}, got {actual}: {raw[:300]}")
    print(f"[PASS] {name} ({actual})")


def main():
    status, raw = request("GET", "/api/v1/health")
    assert_status("Route 18 GET /api/v1/health", 200, status, raw)

    status, raw = request("GET", f"/dashboard/{JOB_ID}")
    assert_status("Frontend SPA /dashboard/{job_id}", 200, status, raw)

    request("DELETE", f"/api/v1/jobs/{JOB_ID}")

    job_payload = {
        "job_id": JOB_ID,
        "title": "Senior Backend Engineer",
        "description": "Build Kafka and Redis pipelines in Python and Java",
        "required_skills": [
            {"name": "python", "weight": 5, "must_have": True},
            {"name": "kafka", "weight": 3, "must_have": False}
        ],
        "nice_to_have_skills": ["docker", "redis"],
        "min_years_experience": 3,
        "min_education": "BACHELOR",
        "weights": {"skills": 0.5, "experience": 0.2, "education": 0.1, "text_similarity": 0.2},
        "top_n": 10,
        "blind_review": False
    }
    status, raw = request("POST", "/api/v1/jobs", job_payload)
    assert_status("Route 1 POST /api/v1/jobs", 201, status, raw)

    status, raw = request("GET", "/api/v1/jobs")
    assert_status("Route 2 GET /api/v1/jobs", 200, status, raw)

    status, raw = request("GET", f"/api/v1/jobs/{JOB_ID}")
    assert_status("Route 3 GET /api/v1/jobs/{id}", 200, status, raw)

    app_payload = {
        "application_id": f"e2e-{JOB_ID}-1",
        "candidate": {"name": "Sara Ali", "email": "sara.e2e@example.com", "location": "Cairo"},
        "skills": ["python", "kafka", "redis"],
        "years_experience": 5,
        "education": "MASTER",
        "cv_text": "Senior backend engineer with 5 years experience in Python, Kafka, Redis, Docker."
    }
    status, raw = request("POST", f"/api/v1/jobs/{JOB_ID}/applications", app_payload)
    assert_status("Route 6 POST /applications", 202, status, raw)

    status, raw = request("POST", f"/api/v1/jobs/{JOB_ID}/applications", app_payload)
    assert_status("Route 6 Idempotent Replay -> 202", 202, status, raw)

    dup_payload = dict(app_payload, application_id=f"e2e-{JOB_ID}-dup")
    status, raw = request("POST", f"/api/v1/jobs/{JOB_ID}/applications", dup_payload)
    assert_status("Route 6 Duplicate Email -> 409", 409, status, raw)

    batch_payload = {
        "applications": [
            {
                "application_id": f"e2e-{JOB_ID}-2",
                "candidate": {"name": "Omar Tarek", "email": "omar.e2e@example.com"},
                "skills": ["python"],
                "years_experience": 2,
                "education": "BACHELOR",
                "cv_text": "Backend developer with Python experience."
            }
        ]
    }
    status, raw = request("POST", f"/api/v1/jobs/{JOB_ID}/applications/batch", batch_payload)
    assert_status("Route 8 POST /applications/batch", 202, status, raw)

    time.sleep(3)

    status, raw = request("GET", f"/api/v1/applications/e2e-{JOB_ID}-1")
    assert_status("Route 9 GET /applications/{id}", 200, status, raw)

    status, raw = request("GET", f"/api/v1/jobs/{JOB_ID}/applications?skill=python&sort=score")
    assert_status("Route 10 GET /jobs/{id}/applications", 200, status, raw)

    status, raw = request(
        "PATCH",
        f"/api/v1/applications/e2e-{JOB_ID}-1/decision",
        {"decision": "SHORTLISTED", "note": "Strong Kafka & Redis profile"}
    )
    assert_status("Route 11 PATCH /decision", 200, status, raw)

    status, raw = request("GET", f"/api/v1/jobs/{JOB_ID}/leaderboard?limit=10&include=breakdown")
    assert_status("Route 12 GET /leaderboard", 200, status, raw)

    status, raw = request("GET", f"/api/v1/jobs/{JOB_ID}/changes?after_seq=0&limit=50")
    assert_status("Route 13 GET /changes", 200, status, raw)

    status, raw = request("GET", f"/api/v1/jobs/{JOB_ID}/stats")
    assert_status("Route 15 GET /jobs/{id}/stats", 200, status, raw)

    status, raw = request("POST", f"/api/v1/jobs/{JOB_ID}/rescore")
    assert_status("Route 16 POST /rescore", 202, status, raw)

    status, raw = request("GET", "/api/v1/stats")
    assert_status("Route 19 GET /api/v1/stats", 200, status, raw)

    status, raw = request(
        "POST",
        f"/api/v1/bonus/jobs/{JOB_ID}/webhooks",
        {"url": "https://hooks.example.com/smart-hiring", "events": ["TOP_CHANGED"]}
    )
    assert_status("Bonus Webhook Register", 201, status, raw)

    status, raw = request(
        "POST",
        f"/api/v1/bonus/applications/e2e-{JOB_ID}-1/interviews",
        {"interviewer": "Lead Engineer", "scheduled_at": "2026-12-20T10:00:00Z"}
    )
    assert_status("Bonus Interview Schedule", 201, status, raw)

    status, raw = request("POST", f"/api/v1/bonus/applications/e2e-{JOB_ID}-1/status-token")
    assert_status("Bonus Candidate Status Token", 201, status, raw)
    token = json.loads(raw)["token"]
    status, raw = request("GET", f"/api/v1/bonus/candidate-status/{token}")
    assert_status("Bonus Candidate Self-Service Lookup", 200, status, raw)

    status, raw = request("POST", f"/api/v1/jobs/{JOB_ID}/close")
    assert_status("Route 5 POST /close", 200, status, raw)

    status, raw = request("DELETE", f"/api/v1/jobs/{JOB_ID}")
    assert_status("Route 17 DELETE /jobs/{id}", 200, status, raw)

    print("\nALL E2E CHECKS PASSED!")


if __name__ == "__main__":
    main()
