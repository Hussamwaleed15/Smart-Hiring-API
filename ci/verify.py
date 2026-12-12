"""Fail-closed evidence checks for Smart Hiring CI."""
import hashlib
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

CONTRACT = "41f3f5574b9f1395d3a59d30fa1cc8f5c4e17bf516459aab4c917cf94bf88c30"
DISTRIBUTION = "bd71102213493060956ec229d946beee57158dbd89d0e62b91bca0fa2c5f3531"
SECRET = re.compile(
    rb"-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY-----|"
    rb"gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|"
    rb"AKIA[A-Z0-9]{16}"
)


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def git(*args):
    return subprocess.check_output(["git", *args])


def snapshot(candidate, state, head, base, merge, evidence):
    def repo_git(*args):
        return subprocess.check_output(["git", "-C", candidate, *args], text=True).strip()
    actual = repo_git("rev-parse", "HEAD")
    if state == "head":
        require(actual == head, f"Head identity mismatch: expected {head}, got {actual}")
    elif state == "merge":
        require(actual == merge, f"Merge identity mismatch: expected {merge}, got {actual}")
        parents = repo_git("show", "-s", "--format=%P", "HEAD")
        require(parents == f"{base} {head}",
                f"Merge parent mismatch: expected {base} {head}, got {parents}")
    else:
        require(False, f"Unknown snapshot state: {state}")
    lines = {
        "state": state,
        "head": head,
        "base": base,
        "actual": actual,
        "tree": repo_git("rev-parse", "HEAD^{tree}"),
    }
    Path(evidence).write_text("".join(f"{key}={value}\n" for key, value in lines.items()),
                              encoding="utf-8")
    print(Path(evidence).read_text(encoding="utf-8"), end="")


def tree(base):
    contents = git("show", "HEAD:docs/API_CONTRACT.md")
    require(hashlib.sha256(contents).hexdigest() == CONTRACT, "API contract SHA-256 mismatch")
    paths = git("diff", "--name-only", "--diff-filter=ACMRT", "-z", base, "HEAD").split(b"\0")
    for name in filter(None, paths):
        path = name.decode("utf-8")
        parts = Path(path.lower()).parts
        require(not any(p in {"private-roster", "internal-team-package", "build", "target", ".gradle"}
                        or p.startswith("internal-team-package-v")
                        or (p.startswith(".env") and p != ".env.example")
                        for p in parts), f"Disallowed tracked path: {path}")
        require(not SECRET.search(git("show", f"HEAD:{path}")), f"Potential credential in {path}")


def wrapper():
    for name in ("build.gradle.kts", "settings.gradle.kts", "gradlew", "gradlew.bat",
                 "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties"):
        require(Path(name).is_file(), f"Missing Gradle input: {name}")
    p = Path("gradle/wrapper/gradle-wrapper.properties").read_text()
    require(hashlib.sha256(Path("gradle/wrapper/gradle-wrapper.jar").read_bytes()).hexdigest()
            == "7d3a4ac4de1c32b59bc6a4eb8ecb8e612ccd0cf1ae1e99f66902da64df296172",
            "Unexpected Gradle Wrapper JAR")
    expected = r"distributionUrl=https\://services.gradle.org/distributions/gradle-8.14.3-bin.zip"
    require([line for line in p.splitlines() if line.startswith("distributionUrl=")] == [expected],
            "Unexpected Gradle distribution URL")
    require([line for line in p.splitlines() if line.startswith("distributionSha256Sum=")]
            == ["distributionSha256Sum=" + DISTRIBUTION], "Gradle checksum pin missing or wrong")


def junit(directory, policy_result):
    result = __import__("json").loads(Path(policy_result).read_text(encoding="utf-8"))
    required = set(result["mandatory_tests"])
    reports = sorted(Path(directory).glob("TEST-*.xml"))
    require(reports, "No JUnit reports")
    seen = set()
    for report in reports:
        suite = ET.parse(report).getroot()
        cases = suite.findall("testcase")
        require(suite.tag == "testsuite" and int(suite.get("tests", "-1")) == len(cases),
                f"Inconsistent JUnit report: {report.name}")
        require(all(int(suite.get(k, "0")) == 0 for k in ("failures", "errors", "skipped")),
                f"Failed, errored or skipped tests: {report.name}")
        for case in cases:
            identity = case.attrib["classname"] + "#" + case.attrib["name"].removesuffix("()")
            require(identity not in seen and all(case.find(k) is None for k in ("failure", "error", "skipped")),
                    f"Invalid or nonpassing case: {identity}")
            seen.add(identity)
    require(seen and required <= seen, "Missing mandatory JUnit cases: " + str(sorted(required - seen)))
    print("Executed and passed:", len(seen), "Failures: 0 Errors: 0 Skipped: 0")
    print(*sorted(seen), sep="\n")


def trusted_junit(directory, policy_result):
    result = __import__("json").loads(Path(policy_result).read_text(encoding="utf-8"))
    required = set(result["trusted_tests"])
    reports = sorted(Path(directory).glob("TEST-*.xml"))
    if not required:
        require(not reports, "Unexpected trusted route reports for a route-free profile")
        print("Trusted runtime route test: not applicable to route-free profile")
        return
    require(reports, "Missing trusted JUnit evidence")
    seen = set()
    for report in reports:
        suite = ET.parse(report).getroot()
        cases = suite.findall("testcase")
        require(suite.tag == "testsuite" and int(suite.get("tests", "-1")) == len(cases),
                f"Inconsistent trusted JUnit report: {report.name}")
        require(all(int(suite.get(k, "0")) == 0 for k in ("failures", "errors", "skipped")),
                f"Failed, errored or skipped trusted tests: {report.name}")
        for case in cases:
            identity = case.attrib["classname"] + "#" + case.attrib["name"].removesuffix("()")
            require(identity not in seen and all(case.find(k) is None for k in ("failure", "error", "skipped")),
                    f"Invalid or nonpassing trusted case: {identity}")
            seen.add(identity)
    require(required <= seen, "Missing trusted JUnit cases: " + str(sorted(required - seen)))
    print("Trusted route qualification passed:", *sorted(seen), sep="\n")


def migrations():
    directory = Path("src/main/resources/db/migration")
    versions = set()
    for file in sorted(directory.glob("*.sql")):
        match = re.fullmatch(r"V([1-9][0-9]*)__[A-Za-z0-9_]+\.sql", file.name)
        require(match and match[1] not in versions and file.read_text(encoding="utf-8").strip(),
                f"Invalid migration filename, duplicate version, or empty file: {file.name}")
        versions.add(match[1])
    require({"1", "2"} <= versions, "Missing baseline migration")
    for name in ("constraints.sql", "query-plan.sql"):
        require(Path("src/test/resources/db", name).stat().st_size, f"Empty SQL fixture: {name}")


if __name__ == "__main__":
    {"snapshot": snapshot, "tree": tree, "wrapper": wrapper, "junit": junit,
     "trusted-junit": trusted_junit,
     "migrations": migrations}[sys.argv[1]](*sys.argv[2:])
