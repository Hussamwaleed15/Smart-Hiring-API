"""Full end-to-end verification of the Smart Hiring API contract (all 19 routes).

Standard library only. Usage:  python scripts/e2e_full.py http://127.0.0.1:8000
Every check is recorded as PASS/FAIL and the run continues, so one failure does not hide others.
All data is synthetic and scoped to one fresh job id, which is deleted at the end (route 17).
Writes a JSON report next to the console output (e2e-report.json in the current directory).
"""
import io
import json
import socket
import sys
import time
import urllib.error
import urllib.request
import uuid
import zipfile

BASE = (sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8000").rstrip("/")
API = BASE + "/api/v1"
RUN = uuid.uuid4().hex[:6]
JOB_ID = 900000 + int(time.time()) % 90000
RESULTS = []


def check(name, ok, detail=""):
    RESULTS.append({"check": name, "result": "PASS" if ok else "FAIL", "detail": str(detail)[:400]})
    print(f"[{'PASS' if ok else 'FAIL'}] {name}" + (f" -- {str(detail)[:200]}" if not ok and detail else ""))
    return ok


def req(method, path, body=None, raw=None, ctype=None, headers=None, timeout=20):
    data, hdrs = None, {"Accept": "application/json"}
    if body is not None:
        data, hdrs["Content-Type"] = json.dumps(body).encode(), "application/json"
    if raw is not None:
        data, hdrs["Content-Type"] = raw, ctype
    hdrs.update(headers or {})
    r = urllib.request.Request(API + path, data=data, headers=hdrs, method=method)
    try:
        with urllib.request.urlopen(r, timeout=timeout) as resp:
            txt = resp.read().decode()
            return resp.status, (json.loads(txt) if txt.strip().startswith(("{", "[")) else txt)
    except urllib.error.HTTPError as e:
        txt = e.read().decode(errors="replace")
        try:
            return e.code, json.loads(txt)
        except ValueError:
            return e.code, txt
    except (urllib.error.URLError, socket.timeout) as e:
        return 0, str(e)


def multipart(fields, file_name, file_bytes, file_type):
    boundary = "----e2e" + uuid.uuid4().hex
    out = io.BytesIO()
    for k, v in fields.items():
        out.write(f"--{boundary}\r\nContent-Disposition: form-data; name=\"{k}\"\r\n\r\n{v}\r\n".encode())
    out.write(
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"cv\"; filename=\"{file_name}\"\r\n"
        f"Content-Type: {file_type}\r\n\r\n".encode()
    )
    out.write(file_bytes)
    out.write(f"\r\n--{boundary}--\r\n".encode())
    return out.getvalue(), f"multipart/form-data; boundary={boundary}"


def make_pdf(text):
    stream = f"BT /F1 12 Tf 72 720 Td ({text}) Tj ET".encode()
    objs = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R "
        b"/Resources << /Font << /F1 5 0 R >> >> >>",
        b"<< /Length " + str(len(stream)).encode() + b" >>\nstream\n" + stream + b"\nendstream",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
    ]
    out = io.BytesIO()
    out.write(b"%PDF-1.4\n")
    offsets = []
    for i, o in enumerate(objs, 1):
        offsets.append(out.tell())
        out.write(f"{i} 0 obj\n".encode() + o + b"\nendobj\n")
    xref = out.tell()
    out.write(f"xref\n0 {len(objs)+1}\n0000000000 65535 f \n".encode())
    for off in offsets:
        out.write(f"{off:010d} 00000 n \n".encode())
    out.write(f"trailer << /Size {len(objs)+1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode())
    return out.getvalue()


def make_docx(text):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("[Content_Types].xml",
                   '<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
                   '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
                   '<Default Extension="xml" ContentType="application/xml"/>'
                   '<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>')
        z.writestr("_rels/.rels",
                   '<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
                   '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>')
        z.writestr("word/document.xml",
                   '<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">'
                   f'<w:body><w:p><w:r><w:t>{text}</w:t></w:r></w:p></w:body></w:document>')
    return buf.getvalue()


def app(n, name, cv, skills=None, years=None, edu=None):
    a = {"application_id": f"e2e-{RUN}-{n}", "candidate": {"name": name, "email": f"{n}.{RUN}@example.test"}, "cv_text": cv}
    if skills is not None:
        a["skills"] = skills
    if years is not None:
        a["years_experience"] = years
    if edu is not None:
        a["education"] = edu
    return a


def wait_scored(expected, timeout=90):
    deadline = time.time() + timeout
    job = {}
    while time.time() < deadline:
        _, job = req("GET", f"/jobs/{JOB_ID}")
        c = job.get("counters", {}) if isinstance(job, dict) else {}
        if c.get("scored", 0) >= expected:
            return True, job
        time.sleep(1)
    return False, job


def read_sse(path, seconds=6, headers=None):
    """Return list of (id, event, data) read from the stream for a few seconds."""
    r = urllib.request.Request(API + path, headers={"Accept": "text/event-stream", **(headers or {})})
    events, cur = [], {}
    try:
        resp = urllib.request.urlopen(r, timeout=seconds)
        end = time.time() + seconds
        while time.time() < end:
            try:
                line = resp.readline().decode().rstrip("\r\n")
            except (socket.timeout, TimeoutError):
                break
            if not line:
                if cur:
                    events.append((cur.get("id"), cur.get("event"), cur.get("data")))
                    cur = {}
                continue
            if line.startswith(":"):
                continue
            k, _, v = line.partition(":")
            cur[k] = v.lstrip()
        resp.close()
    except Exception as e:  # noqa: BLE001
        return events, str(e)
    return events, None


def main():
    print(f"Target {BASE}  job_id={JOB_ID}  run={RUN}")
    # Readiness: right after a restart the Kafka probe can briefly fail; allow up to 60 s to settle.
    for _ in range(30):
        s, b = req("GET", "/health")
        if s == 200:
            break
        time.sleep(2)
    check("R18 health 200 ok (dependencies reachable)", s == 200 and b.get("status") == "ok", b)
    s, before = req("GET", "/stats")
    check("R19 global stats 200", s == 200 and "queue_lag" in before, before)

    job = {
        "job_id": JOB_ID, "title": f"E2E Backend Engineer {RUN}",
        "description": "Build Kafka and Redis pipelines in Java and Python with PostgreSQL",
        "location": "Cairo", "remote": True,
        "required_skills": [{"name": "java", "weight": 5, "must_have": True},
                            {"name": "kafka", "weight": 3}, {"name": "redis", "weight": 2}],
        "nice_to_have_skills": ["docker"], "min_years_experience": 3, "min_education": "BACHELOR",
        "weights": {"skills": 0.5, "experience": 0.2, "education": 0.1, "text_similarity": 0.2},
        "top_n": 5, "blind_review": False,
    }
    s, b = req("POST", "/jobs", job)
    check("R1 create job 201", s == 201 and b.get("version") == 1, b)
    s, b = req("POST", "/jobs", job)
    check("R1 duplicate job id 409 JOB_ALREADY_EXISTS", s == 409, b)
    s, b = req("GET", "/jobs?status=open&limit=1&offset=0")
    check("R2 list jobs paginated (limit honoured, total present)",
          s == 200 and len(b.get("jobs", [])) <= 1 and b.get("total", 0) >= 1, b)
    s, b = req("GET", f"/jobs/{JOB_ID}")
    check("R3 get job 200 with counters", s == 200 and b.get("status") == "OPEN" and "counters" in b, b)
    s, b = req("GET", "/jobs/999999999")
    check("R3 unknown job 404", s == 404, b)

    strong = "Senior Java engineer, 8 years Kafka, Redis, Docker, PostgreSQL. MSc Computer Science."
    apps = [
        app("strong", "Strong Candidate", strong, ["java", "kafka", "redis", "docker"], 8, "MASTER"),
        app("avg", "Average Candidate", "Java developer 4 years with some Kafka. BSc.", ["java", "kafka"], 4, "BACHELOR"),
        app("weak", "Weak Candidate", "Junior Java developer, 1 year. High school.", ["java"], 1, "HIGH_SCHOOL"),
        app("ko", "Knockout Candidate", "Python developer, Kafka and Redis, 6 years.", ["python", "kafka", "redis"], 6, "MASTER"),
    ]
    for a in apps:
        s, b = req("POST", f"/jobs/{JOB_ID}/applications", a)
        check(f"R6 apply JSON {a['application_id']} 202", s == 202 and b.get("status") == "accepted", b)
    s, b = req("POST", f"/jobs/{JOB_ID}/applications", apps[0])
    check("R6 idempotent replay same application_id -> 202 duplicate:true", s == 202 and b.get("duplicate") is True, b)
    clash = dict(apps[0], application_id=f"e2e-{RUN}-clash")
    s, b = req("POST", f"/jobs/{JOB_ID}/applications", clash)
    check("R6 same email, new id -> 409 DUPLICATE_APPLICATION", s == 409 and b.get("code") == "DUPLICATE_APPLICATION", b)
    s, b = req("POST", f"/jobs/{JOB_ID}/applications", {"candidate": {"name": "x", "email": "bad"}, "cv_text": "x"})
    check("R6 invalid email rejected 4xx", 400 <= s < 500, b)

    files = [
        ("txt", "cv.txt", b"Java engineer 5 years Kafka Redis BSc", "text/plain"),
        ("pdf", "cv.pdf", make_pdf("Java engineer 6 years Kafka Redis Docker MSc"), "application/pdf"),
        ("docx", "cv.docx", make_docx("Java engineer 7 years Kafka Redis PostgreSQL BSc"),
         "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    ]
    for kind, fname, data, typ in files:
        raw, ct = multipart({"name": f"Upload {kind}", "email": f"up-{kind}.{RUN}@example.test",
                             "application_id": f"e2e-{RUN}-up-{kind}"}, fname, data, typ)
        s, b = req("POST", f"/jobs/{JOB_ID}/applications/upload", raw=raw, ctype=ct)
        check(f"R7 upload {kind.upper()} via 'cv' part 202", s == 202, b)
    # 2 MB DOCX whose extracted text is small: proves the multipart limit is above Spring's 1 MB default
    # without hitting the separate 100 000-character extracted-text limit.
    pad = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(make_docx("Java engineer 4 years Kafka BSc")), "r") as src, \
            zipfile.ZipFile(pad, "w", zipfile.ZIP_STORED) as dst:
        for item in src.infolist():
            dst.writestr(item.filename, src.read(item.filename))
        dst.writestr("word/media/padding.bin", uuid.uuid4().bytes * (2 * 1024 * 1024 // 16))
    raw, ct = multipart({"name": "Big File", "email": f"big.{RUN}@example.test", "application_id": f"e2e-{RUN}-big"},
                        "big.docx", pad.getvalue(),
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
    s, b = req("POST", f"/jobs/{JOB_ID}/applications/upload", raw=raw, ctype=ct, timeout=60)
    check("R7 2 MB CV accepted (contract limit 5 MB)", s == 202, (s, b))
    huge = b"x" * (5 * 1024 * 1024 + 10)
    raw, ct = multipart({"name": "Huge File", "email": f"huge.{RUN}@example.test"}, "huge.txt", huge, "text/plain")
    s, b = req("POST", f"/jobs/{JOB_ID}/applications/upload", raw=raw, ctype=ct, timeout=60)
    check("R7 >5 MB CV rejected 413", s == 413, (s, b))
    raw, ct = multipart({"name": "Unreadable", "email": f"bad.{RUN}@example.test", "application_id": f"e2e-{RUN}-badpdf"},
                        "broken.pdf", b"not really a pdf", "application/pdf")
    s, b = req("POST", f"/jobs/{JOB_ID}/applications/upload", raw=raw, ctype=ct)
    check("R7 unreadable file accepted 202 (scored later as FAILED)", s == 202, (s, b))
    raw, ct = multipart({"name": "Bad Type", "email": f"png.{RUN}@example.test"}, "photo.png", b"\x89PNG", "image/png")
    s, b = req("POST", f"/jobs/{JOB_ID}/applications/upload", raw=raw, ctype=ct)
    check("R7 unsupported file type 415", s == 415, (s, b))

    batch = [app(f"b{i}", f"Batch {i}", f"Java Kafka engineer {i} years BSc", ["java", "kafka"], i % 9, "BACHELOR")
             for i in range(1, 21)]
    batch.append(app("b1", "Batch 1", "replay", ["java"], 1, "BACHELOR"))          # idempotent replay
    batch.append(dict(app("bdup", "Dup", "Java", ["java"], 1, "BACHELOR"), candidate={"name": "Dup", "email": f"b1.{RUN}@example.test"}))
    batch.append({"application_id": f"e2e-{RUN}-bbad", "candidate": {"name": "Bad", "email": "nope"}, "cv_text": "x"})
    s, b = req("POST", f"/jobs/{JOB_ID}/applications/batch", {"applications": batch})
    check("R8 batch 202 accepted=20 duplicates=1 rejected=2",
          s == 202 and b.get("accepted") == 20 and b.get("duplicates") == 1 and b.get("rejected") == 2, b)

    expected = 4 + 3 + 1 + 20  # scored; +1 unreadable (FAILED) counted separately
    ok, jobv = wait_scored(expected)
    check(f"Async scoring completes ({expected} scored via Kafka)", ok, jobv.get("counters") if isinstance(jobv, dict) else jobv)
    want = {a["application_id"] for a in apps} | {f"e2e-{RUN}-up-{k}" for k in ("txt", "pdf", "docx")} \
        | {f"e2e-{RUN}-big"} | {f"e2e-{RUN}-b{i}" for i in range(1, 21)}
    missing = []
    for aid in sorted(want):
        st_, a_ = req("GET", f"/applications/{aid}")
        if st_ != 200 or a_.get("processing_status") != "SCORED":
            missing.append((aid, st_, a_.get("processing_status") if isinstance(a_, dict) else a_))
    check("Every accepted application is persisted and SCORED (no loss)", not missing, missing)

    s, lb = req("GET", f"/jobs/{JOB_ID}/leaderboard?limit=100&include=breakdown")
    entries = lb.get("entries", []) if isinstance(lb, dict) else []
    scores = [e["score"] for e in entries]
    check("R12 leaderboard 200", s == 200 and len(entries) > 0, lb)
    check("R12 scores sorted descending", scores == sorted(scores, reverse=True), scores[:10])
    check("R12 ranks are 1..n", [e["rank"] for e in entries] == list(range(1, len(entries) + 1)))
    ids = [e["application_id"] for e in entries]
    check("R12 knocked-out candidate (missing must-have java) not ranked", f"e2e-{RUN}-ko" not in ids)
    check("R12 strong > average > weak", all(x in ids for x in (f"e2e-{RUN}-strong", f"e2e-{RUN}-avg", f"e2e-{RUN}-weak"))
          and ids.index(f"e2e-{RUN}-strong") < ids.index(f"e2e-{RUN}-avg") < ids.index(f"e2e-{RUN}-weak"), ids[:8])
    check("R12 breakdown included", bool(entries) and "breakdown" in entries[0])
    s, lbk = req("GET", f"/jobs/{JOB_ID}/leaderboard?limit=200&include_knocked_out=true")
    check("R12 include_knocked_out appends KO with rank null",
          any(e["application_id"] == f"e2e-{RUN}-ko" and e["rank"] is None for e in lbk.get("entries", [])))
    s, p2 = req("GET", f"/jobs/{JOB_ID}/leaderboard?limit=5&offset=5")
    check("R12 offset pagination returns next page", s == 200 and [e["rank"] for e in p2.get("entries", [])][:1] == [6], p2)

    s, a9 = req("GET", f"/applications/e2e-{RUN}-strong")
    check("R9 application detail SCORED with breakdown", s == 200 and a9.get("processing_status") == "SCORED" and a9.get("breakdown"), a9)
    s, ko = req("GET", f"/applications/e2e-{RUN}-ko")
    check("R9 knocked-out application has knocked_out=true, rank null", s == 200 and ko.get("knocked_out") is True and ko.get("rank") is None, ko)
    s, a10 = req("GET", f"/jobs/{JOB_ID}/applications?q=strong&limit=10")
    check("R10 search by name", s == 200 and any(x["application_id"] == f"e2e-{RUN}-strong" for x in a10.get("applications", [])), a10)
    s, a10b = req("GET", f"/jobs/{JOB_ID}/applications?limit=10&offset=0")
    check("R10 total is exact (incl. FAILED)", s == 200 and a10b.get("total") == expected + 1,
          a10b.get("total") if isinstance(a10b, dict) else a10b)
    s, bad = req("GET", f"/applications/e2e-{RUN}-badpdf")
    check("R9 unreadable upload is FAILED", s == 200 and bad.get("processing_status") == "FAILED", bad)

    s, snap = req("GET", f"/jobs/{JOB_ID}/leaderboard?limit=1")
    seq0 = snap.get("change_seq", 0)
    s, d = req("PATCH", f"/applications/e2e-{RUN}-strong/decision", {"decision": "SHORTLISTED", "note": "e2e note"})
    check("R11 decision update 200", s == 200 and d.get("decision") == "SHORTLISTED", d)
    s, d = req("PATCH", f"/applications/e2e-{RUN}-strong/decision", {"decision": "MAYBE"})
    check("R11 invalid decision 422", s == 422, d)
    time.sleep(1)
    s, ch = req("GET", f"/jobs/{JOB_ID}/changes?after_seq={seq0}&limit=100")
    types = [c.get("type") for c in ch.get("changes", [])] if isinstance(ch, dict) else []
    check("R13 change feed has DECISION_CHANGED after snapshot", s == 200 and "DECISION_CHANGED" in types, ch)
    s, chall = req("GET", f"/jobs/{JOB_ID}/changes?after_seq=0&limit=1000")
    all_types = {c.get("type") for c in chall.get("changes", [])} if isinstance(chall, dict) else set()
    check("R13 contract: APPLICATION_SCORED events emitted (one per scored app)", "APPLICATION_SCORED" in all_types,
          f"types seen: {sorted(all_types)}")
    seqs = [c.get("seq") for c in chall.get("changes", [])] if isinstance(chall, dict) else []
    check("R13 seq strictly increasing", seqs == sorted(set(seqs)), seqs[:10])

    ev, err = read_sse(f"/jobs/{JOB_ID}/stream?after_seq=0", seconds=4)
    check("R14 SSE replays stored events with id/event lines", any(e[0] and e[1] for e in ev), err or ev[:3])
    check("R14 SSE STATS heartbeat event", any(e[1] == "STATS" for e in ev), [e[1] for e in ev][:10])
    if ev:
        last_id = max(int(e[0]) for e in ev if e[0])
        ev2, _ = read_sse(f"/jobs/{JOB_ID}/stream", seconds=3, headers={"Last-Event-ID": str(last_id)})
        check("R14 Last-Event-ID reconnect: no replay of already-seen seq",
              all(int(e[0]) > last_id for e in ev2 if e[0]), [e[0] for e in ev2 if e[0]][:5])

    s, st = req("GET", f"/jobs/{JOB_ID}/stats")
    check("R15 job analytics funnel/histogram/coverage",
          s == 200 and st.get("funnel", {}).get("received") == expected + 1
          and st.get("funnel", {}).get("failed") == 1
          and sum(st.get("score_histogram", {}).values()) == expected
          and isinstance(st.get("skill_coverage"), list), st)

    s, up = req("PATCH", f"/jobs/{JOB_ID}", {"min_years_experience": 5})
    check("R4 update job -> version 2, rescoring", s == 200 and up.get("version") == 2 and up.get("rescoring") is True, up)
    deadline, rescored = time.time() + 90, False
    while time.time() < deadline and not rescored:
        _, a = req("GET", f"/applications/e2e-{RUN}-avg")
        rescored = isinstance(a, dict) and a.get("scored_version") == 2
        time.sleep(1)
    check("Automatic rescoring after job change (scored_version=2)", rescored)
    _, a_dec = req("GET", f"/applications/e2e-{RUN}-strong")
    check("Decision survives rescoring", a_dec.get("decision") == "SHORTLISTED", a_dec.get("decision"))
    s, rs = req("POST", f"/jobs/{JOB_ID}/rescore")
    check("R16 force rescore 202", s == 202, rs)
    s, tok = req("POST", f"/jobs/{JOB_ID}/stream-token")
    token = tok.get("stream_token") if isinstance(tok, dict) else None
    check("SSE stream token issued (optional route)", s == 200 and bool(token) and len(token) >= 32, tok)
    if token:
        ev_t, err_t = read_sse(f"/jobs/{JOB_ID}/stream?after_seq=0&stream_token={token}", seconds=3)
        check("SSE accepts stream_token", any(e[1] for e in ev_t), err_t or ev_t[:2])

    s, cl = req("POST", f"/jobs/{JOB_ID}/close")
    check("R5 close job 200", s == 200 and cl.get("status") == "closed", cl)
    s, cl2 = req("POST", f"/jobs/{JOB_ID}/close")
    check("R5 close is idempotent", s == 200, cl2)
    # Rescoring is asynchronous (Kafka) and may be redelivered after a transient send timeout, so poll for the
    # complete feed instead of sleeping a fixed time.
    wanted = {"APPLICATION_SCORED", "TOP_CHANGED", "DECISION_CHANGED", "JOB_UPDATED", "RESCORE_COMPLETED", "JOB_CLOSED"}
    deadline, changes, kinds = time.time() + 45, [], set()
    while True:
        s, feed = req("GET", f"/jobs/{JOB_ID}/changes?after_seq=0&limit=1000")
        changes = feed.get("changes", []) if isinstance(feed, dict) else []
        kinds = {c.get("type") for c in changes}
        if wanted <= kinds or time.time() > deadline:
            break
        time.sleep(1)
    for needed in ("APPLICATION_SCORED", "TOP_CHANGED", "DECISION_CHANGED", "JOB_UPDATED", "RESCORE_COMPLETED", "JOB_CLOSED"):
        check(f"R13 feed contains {needed}", needed in kinds, sorted(kinds))
    seq_all = [c.get("seq") for c in changes]
    check("R13 one strictly increasing sequence across all event types", seq_all == sorted(set(seq_all)) and len(seq_all) > 0,
          seq_all[-12:])
    s, b = req("POST", f"/jobs/{JOB_ID}/applications", app("late", "Late", "Java", ["java"], 5, "BACHELOR"))
    check("R6 apply to closed job -> 409 JOB_CLOSED", s == 409 and b.get("code") == "JOB_CLOSED", b)

    if "--keep" in sys.argv:
        print(f"--keep: job {JOB_ID} left in place for inspection")
        return 1
    s, dl = req("DELETE", f"/jobs/{JOB_ID}")
    check("R17 delete job (scoped cleanup)", s == 200 and dl.get("status") == "deleted", dl)
    s, gone = req("GET", f"/jobs/{JOB_ID}")
    check("R17 job gone afterwards 404", s == 404, gone)
    s, after = req("GET", "/stats")
    check("R19 queue_lag returns to 0", s == 200 and after.get("queue_lag", 1) == 0, after)

    s, spa = 0, ""
    try:
        with urllib.request.urlopen(BASE + "/", timeout=10) as r:
            s, spa = r.status, r.read(400).decode(errors="replace")
    except Exception as e:  # noqa: BLE001
        spa = str(e)
    check("SPA served at /", s == 200 and "<div id=\"root\"" in spa, spa[:120])

    # Every client-side route must load when opened directly (reload, bookmark, link in an email).
    for route in ("/apply", f"/apply/{JOB_ID}", f"/dashboard/{JOB_ID}", f"/compare/{JOB_ID}", f"/report/{JOB_ID}",
                  "/monitoring", "/track/AbCdEf0123456789xyz"):
        s, body = 0, ""
        try:
            with urllib.request.urlopen(BASE + route, timeout=10) as r:
                s, body = r.status, r.read(400).decode(errors="replace")
        except Exception as e:  # noqa: BLE001
            body = str(e)
        check(f"SPA deep link {route.split('/')[1]}", s == 200 and "<div id=\"root\"" in body, body[:80])

    passed = sum(r["result"] == "PASS" for r in RESULTS)
    print(f"\n===== E2E SUMMARY: {passed}/{len(RESULTS)} passed =====")
    with open("e2e-report.json", "w", encoding="utf-8") as f:
        json.dump({"target": BASE, "job_id": JOB_ID, "run": RUN, "passed": passed, "total": len(RESULTS),
                   "results": RESULTS}, f, indent=2)
    return 0 if passed == len(RESULTS) else 1


if __name__ == "__main__":
    sys.exit(main())
