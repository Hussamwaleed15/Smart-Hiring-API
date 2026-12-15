"""Qualify the Issue #9 route scope against the accepted create-job baseline."""
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
import xml.etree.ElementTree as ET

from test_ci_policy import ROOT, route_policy, scope_authorization, verify


BASE = "a327ef31fdaaf3eef8872dc112b0ff1876d7e213"
PRE_CREATE = "7dbd41b930642a11baeca1d7c168777fe1c71189"
POST = {"method": "POST", "path": "/api/v1/jobs"}
LIST = {"method": "GET", "path": "/api/v1/jobs"}
GET = {"method": "GET", "path": "/api/v1/jobs/{job_id}"}
EXPECTED_ISSUE9 = {
    "verifiesExactRuntimeRouteInventory",
    "listsEmptyAndDefaultsWithExactEnvelope",
    "filtersAndPaginatesSignedIdsInOrder",
    "returnsExactJobViewAndDurableCounters",
    "rejectsInvalidQueriesAndOverflowWithoutExecutingSql",
    "totalAndPageStayConsistentDuringConcurrentWrites",
    "measuresActualQueriesAndPlansWithOneStatementPerLookup",
    "mapsRealDatabaseUnavailabilityToContractEnvelope",
}


class Issue9ScopeTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.policy_path = ROOT / "ci/policy/routes.json"
        self.policy = json.loads(self.policy_path.read_text(encoding="utf-8"))
        self.result = self.root / "result.json"

    def inventory(self, routes, unsupported=()):
        path = self.root / "inventory.json"
        path.write_text(json.dumps({"trusted_evidence_version": 1,
                                    "routes": routes,
                                    "unsupported_registrations": list(unsupported)}), encoding="utf-8")
        return path

    def authorize(self, routes, scope="scope:issue-9", base=BASE, policy=None):
        route_policy.verify(policy or self.policy_path, self.inventory(routes),
                            scope, self.result, base)
        return json.loads(self.result.read_text(encoding="utf-8"))

    def test_scoped_head_and_merge_keep_create_and_require_exact_retrieval_routes(self):
        for state in ("head", "merge"):
            with self.subTest(state=state):
                result = self.authorize([POST, LIST, GET])
                self.assertEqual("create-job-v1", result["matched_profile"])
                self.assertEqual(["jobs.create", "jobs.get", "jobs.list"], result["authorized_route_ids"])
                self.assertEqual(20, len(result["mandatory_tests"]))
                self.assertEqual(self.policy["trusted_tests"], result["trusted_tests"])

    def test_issue9_methods_are_real_and_inherited_issue8_identities_remain(self):
        source = (ROOT / "src/test/java/com/smarthiring/jobs/JobRetrievalPostgresTests.java").read_text(
            encoding="utf-8") if (ROOT / "src/test/java/com/smarthiring/jobs/JobRetrievalPostgresTests.java").exists() else None
        names = {identity.split("#")[1] for identity in self.policy["scopes"]["issue-9"]["mandatory_tests"]
                 if "JobRetrievalPostgresTests#" in identity}
        self.assertEqual(EXPECTED_ISSUE9, names)
        if source is not None:
            for name in names:
                self.assertIn("void " + name + "(", source)
        inherited = set(self.policy["scopes"]["issue-8"]["mandatory_tests"])
        self.assertEqual(8, len(inherited))
        self.assertTrue(inherited <= set(self.policy["scopes"]["issue-9"]["mandatory_tests"]))

    def test_missing_create_or_either_retrieval_route_and_extra_routes_fail(self):
        cases = ([LIST, GET], [POST, GET], [POST, LIST],
                 [POST, LIST, GET, {"method": "DELETE", "path": "/api/v1/jobs/1"}],
                 [POST, LIST, {"method": "POST", "path": "/api/v1/jobs/{job_id}"}])
        for routes in cases:
            with self.subTest(routes=routes), self.assertRaises(SystemExit):
                self.authorize(routes)

    def test_unscoped_historical_and_pre_activation_snapshots_fail_closed(self):
        self.assertEqual("skeleton-v1", self.authorize([], "", PRE_CREATE)["matched_profile"])
        self.assertEqual("create-job-v1", self.authorize([POST], "", BASE)["matched_profile"])
        for scope, base in (("", BASE), ("scope:issue-9", PRE_CREATE),
                            ("scope:issue-9", None), ("scope:issue-8", BASE)):
            with self.subTest(scope=scope, base=base), self.assertRaises(SystemExit):
                self.authorize([POST, LIST, GET], scope, base)

    def test_missing_each_mandatory_identity_fails_junit_evidence(self):
        required = self.authorize([POST, LIST, GET])["mandatory_tests"]
        for missing in required:
            with self.subTest(missing=missing):
                suite = ET.Element("testsuite", tests=str(len(required) - 1))
                for identity in required:
                    if identity != missing:
                        classname, method = identity.split("#")
                        ET.SubElement(suite, "testcase", classname=classname, name=method)
                ET.ElementTree(suite).write(self.root / "TEST-scope.xml", encoding="utf-8")
                with self.assertRaises(SystemExit) as caught:
                    verify.junit(str(self.root), str(self.result))
                self.assertIn(missing, str(caught.exception))

    def test_skipped_failed_and_missing_trusted_evidence_remain_rejected(self):
        required = self.authorize([POST, LIST, GET])["mandatory_tests"]
        for outcome in ("skipped", "failure", "error"):
            with self.subTest(outcome=outcome):
                suite = ET.Element("testsuite", tests=str(len(required)),
                                   **{outcome + "s" if outcome != "skipped" else "skipped": "1"})
                for identity in required:
                    classname, method = identity.split("#")
                    case = ET.SubElement(suite, "testcase", classname=classname, name=method)
                    if identity == required[0]:
                        ET.SubElement(case, outcome)
                ET.ElementTree(suite).write(self.root / "TEST-scope.xml", encoding="utf-8")
                with self.assertRaises(SystemExit):
                    verify.junit(str(self.root), str(self.result))
        with self.assertRaises(SystemExit):
            verify.trusted_junit(str(self.root / "missing-trusted"), str(self.result))

    def test_old_trusted_base_cannot_accept_candidate_policy(self):
        old = subprocess.check_output(["git", "show", f"{BASE}:ci/policy/routes.json"],
                                      cwd=ROOT, text=True)
        old_policy = self.root / "old-policy.json"
        old_policy.write_text(old, encoding="utf-8")
        with self.assertRaises(SystemExit):
            self.authorize([POST, LIST, GET], policy=old_policy)

    def test_issue_owner_reviewer_and_scope_combination_are_enforced(self):
        pr = {"number": 9, "user": {"login": "Hussamwaleed15"},
              "title": "Hussam_#9", "base": {"ref": "main", "sha": BASE},
              "head": {"sha": "a" * 40},
              "labels": [{"name": "scope:issue-9"}],
              "requested_reviewers": [{"login": "ahmedtaha808"}]}
        event = self.root / "event.json"
        event.write_text(json.dumps({"pull_request": pr}), encoding="utf-8")
        context = {"authorization_evidence_version": 2,
                   "event": scope_authorization.event_identity(pr),
                   "pr": scope_authorization.pr_identity(pr),
                   "scopes": ["issue-9"],
                   "issues": [{"number": 9, "title": self.policy["scopes"]["issue-9"]["issue_title"],
                               "state": "open", "assignees": ["Hussamwaleed15"]}],
                   "reviews": []}
        path = self.root / "context.json"
        path.write_text(json.dumps(context), encoding="utf-8")
        scope_authorization.verify(str(self.policy_path), str(event), str(path))
        for change in (lambda c: c["issues"][0].update(assignees=[]),
                       lambda c: c["pr"].update(author="other"),
                       lambda c: c["pr"].update(requested_reviewers=[]),
                       lambda c: c["pr"].update(labels=["scope:issue-8", "scope:issue-9"])):
            damaged = json.loads(json.dumps(context))
            change(damaged)
            path.write_text(json.dumps(damaged), encoding="utf-8")
            with self.assertRaises(SystemExit):
                scope_authorization.verify(str(self.policy_path), str(event), str(path))


if __name__ == "__main__":
    unittest.main()
