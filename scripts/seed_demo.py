"""Reproducible synthetic demonstration dataset for the isolated Smart Hiring stack.

Usage:  python scripts/seed_demo.py [base_url] [--reset-only]
Creates jobs 7001-7003 with synthetic candidates (strong / average / weak / knocked-out), recruiter decisions,
interviews and a candidate tracking link. --reset deletes ONLY jobs 7001-7003 (route 17) and nothing else.
All names and e-mails are fictional (example.test domain). Standard library only.
"""
import json
import random
import sys
import time
import urllib.error
import urllib.request

BASE = next((a for a in sys.argv[1:] if a.startswith("http")), "http://127.0.0.1:8001").rstrip("/") + "/api/v1"
DEMO_JOB_IDS = (7001, 7002, 7003)
RNG = random.Random(20261217)  # fixed seed -> same dataset every time

FIRST = ["Mona", "Karim", "Sara", "Omar", "Nour", "Youssef", "Lina", "Tarek", "Heba", "Ali", "Mariam", "Ahmed",
         "Salma", "Mostafa", "Farida", "Hassan", "Yara", "Ziad", "Dina", "Khaled"]
LAST = ["Fathy", "Nabil", "Ali", "Hassan", "Adel", "Samir", "Mahmoud", "Ibrahim", "Saeed", "Mansour"]


def call(method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method,
                                 headers={"Content-Type": "application/json", "Accept": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read() or b"{}")
        except ValueError:
            return e.code, {}


JOBS = [
    {"job_id": 7001, "title": "Senior Backend Engineer (Demo)", "description": "Java, Spring Boot, Kafka and Redis services at scale with PostgreSQL",
     "location": "Cairo", "remote": True,
     "required_skills": [{"name": "java", "weight": 5, "must_have": True}, {"name": "kafka", "weight": 3},
                         {"name": "redis", "weight": 2}, {"name": "postgresql", "weight": 2}],
     "nice_to_have_skills": ["docker", "kubernetes"], "min_years_experience": 4, "min_education": "BACHELOR",
     "weights": {"skills": 0.5, "experience": 0.2, "education": 0.1, "text_similarity": 0.2}, "top_n": 5, "blind_review": False},
    {"job_id": 7002, "title": "Frontend Engineer — React (Demo, blind review)", "description": "React, TypeScript, accessibility and design systems",
     "location": "Alexandria", "remote": False,
     "required_skills": [{"name": "react", "weight": 5, "must_have": True}, {"name": "typescript", "weight": 4},
                         {"name": "css", "weight": 2}],
     "nice_to_have_skills": ["vite", "testing"], "min_years_experience": 2, "min_education": "BACHELOR",
     "weights": {"skills": 0.45, "experience": 0.2, "education": 0.1, "text_similarity": 0.25}, "top_n": 5, "blind_review": True},
    {"job_id": 7003, "title": "Data Analyst (Demo, closed)", "description": "SQL, Python and dashboards for business intelligence",
     "location": "Giza", "remote": True,
     "required_skills": [{"name": "sql", "weight": 5, "must_have": True}, {"name": "python", "weight": 3},
                         {"name": "power bi", "weight": 2}],
     "nice_to_have_skills": ["excel"], "min_years_experience": 1, "min_education": "BACHELOR",
     "weights": {"skills": 0.5, "experience": 0.2, "education": 0.15, "text_similarity": 0.15}, "top_n": 5, "blind_review": False},
]


def candidate(job, i, tier):
    req = [s["name"] for s in job["required_skills"]]
    nice = job["nice_to_have_skills"]
    name = f"{FIRST[i % len(FIRST)]} {LAST[(i * 7) % len(LAST)]}"
    if tier == "strong":
        skills, years, edu = req + nice, RNG.randint(6, 10), RNG.choice(["MASTER", "PHD"])
    elif tier == "average":
        skills, years, edu = req[:2] + nice[:1], RNG.randint(3, 5), "BACHELOR"
    elif tier == "weak":
        skills, years, edu = req[:1], RNG.randint(0, 2), RNG.choice(["HIGH_SCHOOL", "BACHELOR"])
    else:  # knocked out: missing the must-have skill
        skills, years, edu = req[1:] + nice, RNG.randint(4, 8), "MASTER"
    cv = f"{name}. {years} years experience with {', '.join(skills)}. {job['description']}."
    return {"application_id": f"demo-{job['job_id']}-{i:03d}",
            "candidate": {"name": name, "email": f"demo{job['job_id']}.{i}@example.test", "location": job["location"]},
            "cv_text": cv, "skills": skills, "years_experience": years, "education": edu}


def reset():
    for jid in DEMO_JOB_IDS:
        s, _ = call("DELETE", f"/jobs/{jid}")
        print(f"reset job {jid}: {s}")


def main():
    reset()
    if "--reset-only" in sys.argv:
        return
    tiers = ["strong"] * 3 + ["average"] * 6 + ["weak"] * 4 + ["knockout"] * 2
    for job in JOBS:
        s, b = call("POST", "/jobs", job)
        print(f"create job {job['job_id']}: {s}")
        apps = [candidate(job, i, tiers[i % len(tiers)]) for i in range(15)]
        s, b = call("POST", f"/jobs/{job['job_id']}/applications/batch", {"applications": apps})
        print(f"  batch: {s} accepted={b.get('accepted')}")
    # wait for asynchronous scoring
    for job in JOBS:
        for _ in range(60):
            _, j = call("GET", f"/jobs/{job['job_id']}")
            if j.get("counters", {}).get("scored", 0) >= 15:
                break
            time.sleep(1)
        print(f"  job {job['job_id']} scored={j.get('counters', {}).get('scored')}")
    # recruiter decisions on the top of job 7001
    _, lb = call("GET", "/jobs/7001/leaderboard?limit=5")
    entries = lb.get("entries", [])
    for e, decision in zip(entries, ["HIRED", "SHORTLISTED", "SHORTLISTED", "NEW", "REJECTED"]):
        call("PATCH", f"/applications/{e['application_id']}/decision", {"decision": decision, "note": "demo"})
    if len(entries) >= 2:
        for e, hours in ((entries[1], 26), (entries[2], 50)):
            when = time.strftime("%Y-%m-%dT%H:00:00Z", time.gmtime(time.time() + hours * 3600))
            s, _ = call("POST", f"/bonus/applications/{e['application_id']}/interviews",
                        {"interviewer": "Dr. Ahmed (demo)", "scheduled_at": when, "meeting_link": "https://meet.example.test/demo"})
            print(f"  interview for {e['application_id']}: {s}")
        s, tok = call("POST", f"/bonus/applications/{entries[1]['application_id']}/status-token")
        if s in (200, 201):
            print(f"  candidate tracking link: http://127.0.0.1:8001/track/{tok['token']}")
    call("POST", "/jobs/7003/close")
    print("demo dataset ready: open http://127.0.0.1:8001/")


if __name__ == "__main__":
    main()
