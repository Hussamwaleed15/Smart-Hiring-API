"""Exercise baseline promotion with isolated Git histories and trusted policy inputs."""
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET

from test_ci_policy import ROOT, scope_authorization, verify


APPROVED = "66defd0f44105612b0e2fb0b77889f9bf93a4999"
POST = {"method": "POST", "path": "/api/v1/jobs"}
GET = {"method": "GET", "path": "/api/v1/jobs"}


class BaselinePromotionTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.git("init", "-q")
        self.git("config", "user.name", "Promotion fixture")
        self.git("config", "user.email", "fixture@example.invalid")
        self.tree = self.git("write-tree")
        self.base = self.commit("pre-promotion")
        self.issue_head = self.commit("approved issue head", self.base)
        self.bridge_head = self.commit("bridge head", self.base)
        self.bridge_merge = self.commit("bridge merge", self.base, self.bridge_head)
        self.integrated = self.commit("issue merge", self.bridge_merge, self.issue_head)
        self.policy = json.loads((ROOT / "ci/policy/routes.json").read_text(encoding="utf-8"))
        self.profile = self.policy["profiles"]["create-job-v1"]
        self.assertEqual(APPROVED, self.profile["requires_base_ancestor"])
        self.profile["requires_base_ancestor"] = self.issue_head
        self.trusted_policy = self.write_json("trusted-policy.json", self.policy)
        legacy = json.loads(json.dumps(self.policy))
        del legacy["profiles"]["create-job-v1"]
        self.old_policy = self.write_json("old-policy.json", legacy)

    def git(self, *args):
        return subprocess.check_output(["git", *args], cwd=self.root, text=True).strip()

    def commit(self, message, *parents):
        options = [arg for parent in parents for arg in ("-p", parent)]
        return self.git("commit-tree", self.tree, *options, "-m", message)

    def write_json(self, name, value):
        path = self.root / name
        path.write_text(json.dumps(value), encoding="utf-8")
        return path

    def run_policy(self, routes, base, scope="", policy=None):
        inventory = self.write_json("inventory.json", {
            "trusted_evidence_version": 1, "routes": routes, "unsupported_registrations": []})
        self.result = self.root / "result.json"
        command = [sys.executable, "-B", str(ROOT / "ci/route_policy.py"),
                   str(policy or self.trusted_policy), str(inventory), scope, str(self.result)]
        if base is not None:
            command.extend(("--base-sha", base))
        return subprocess.run(command, cwd=self.root, capture_output=True, text=True, check=False)

    def assert_profile(self, expected, routes, base, scope="", policy=None):
        result = self.run_policy(routes, base, scope, policy)
        self.assertEqual(0, result.returncode, result.stderr)
        data = json.loads(self.result.read_text(encoding="utf-8"))
        self.assertEqual(expected, data["matched_profile"])
        return data

    def assert_rejected(self, routes, base, message, *, scope="", policy=None):
        result = self.run_policy(routes, base, scope, policy)
        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertIn(message, result.stderr)

    def test_old_base_accepts_both_bridge_skeleton_snapshots_and_rejects_late_promotion(self):
        for state, actual in (("head", self.bridge_head), ("merge", self.bridge_merge)):
            self.git("checkout", "--detach", actual)
            verify.snapshot(str(self.root), state, self.bridge_head, self.base,
                            self.bridge_merge, self.root / "identity.txt")
            self.assert_profile("skeleton-v1", [], self.base, policy=self.old_policy)
        self.assert_rejected([POST], self.integrated, "unauthorized", policy=self.old_policy)

    def test_only_trusted_base_can_activate_even_when_candidate_contains_approved_head(self):
        self.git("checkout", "--detach", self.integrated)
        self.assert_rejected([POST], self.bridge_merge, "unauthorized")
        self.assert_rejected([POST], self.base, "unauthorized")
        self.assert_rejected([POST], None, "unauthorized")
        self.assert_rejected([POST], "invalid", "Invalid trusted profile activation identity")
        self.assert_rejected([POST], "f" * 40, "Could not verify trusted profile ancestry")
        missing_activation = json.loads(json.dumps(self.policy))
        missing_activation["profiles"]["create-job-v1"]["requires_base_ancestor"] = "f" * 40
        self.assert_rejected([POST], self.integrated, "Could not verify trusted profile ancestry",
                             policy=self.write_json("missing-activation.json", missing_activation))

    def test_squash_and_rebase_histories_do_not_activate(self):
        for message in ("squashed patch", "rebased patch with rewritten identity"):
            rewritten = self.commit(message, self.bridge_merge)
            self.assert_rejected([POST], rewritten, "unauthorized")

    def test_existing_scope_qualifies_head_and_prospective_merge_before_activation(self):
        for actual in (self.issue_head, self.integrated):
            self.git("checkout", "--detach", actual)
            result = self.assert_profile("skeleton-v1", [POST], self.bridge_merge, "scope:issue-8")
            self.assertEqual(["jobs.create"], result["authorized_route_ids"])
        self.assert_rejected([], self.bridge_merge, "missing", scope="scope:issue-8")

    def test_activated_profile_is_exact_and_historical_skeleton_still_qualifies(self):
        self.git("checkout", "--detach", self.base)
        history = self.assert_profile("skeleton-v1", [], self.integrated)
        self.assertIn("com.smarthiring.ContractBoundaryTests#skeletonDeclaresNoHttpRoutes",
                      history["mandatory_tests"])
        result = self.assert_profile("create-job-v1", [POST], self.integrated)
        self.assertEqual(["jobs.create"], result["authorized_route_ids"])
        self.assertEqual(self.policy["trusted_tests"], result["trusted_tests"])
        for routes in ([GET], [POST, GET]):
            self.assert_rejected(routes, self.integrated, "unauthorized")

    def test_candidate_policy_cannot_authorize_its_own_route(self):
        candidate = json.loads(json.dumps(self.policy))
        candidate["profiles"]["skeleton-v1"]["routes"] = ["jobs.list"]
        (self.root / "ci/policy").mkdir(parents=True)
        self.write_json("ci/policy/routes.json", candidate)
        self.assert_rejected([GET], self.integrated, "unauthorized")

    def test_each_of_the_eight_issue_tests_is_required_after_activation(self):
        result = self.assert_profile("create-job-v1", [POST], self.integrated)
        issue_tests = set(self.policy["scopes"]["issue-8"]["mandatory_tests"])
        self.assertEqual(8, len(issue_tests))
        self.assertEqual(issue_tests | set(self.policy["always_mandatory_tests"]),
                         set(result["mandatory_tests"]))
        for omitted in [None, *sorted(issue_tests)]:
            with self.subTest(omitted=omitted):
                ids = [identity for identity in result["mandatory_tests"] if identity != omitted]
                suite = ET.Element("testsuite", tests=str(len(ids)))
                for identity in ids:
                    classname, method = identity.split("#")
                    ET.SubElement(suite, "testcase", classname=classname, name=method)
                ET.ElementTree(suite).write(self.root / "TEST-promotion.xml", encoding="utf-8")
                if omitted is None:
                    verify.junit(str(self.root), str(self.result))
                else:
                    with self.assertRaises(SystemExit) as caught:
                        verify.junit(str(self.root), str(self.result))
                    self.assertIn(omitted, str(caught.exception))

    def test_checkout_with_full_history_can_verify_from_a_historical_head(self):
        self.git("update-ref", "refs/heads/integrated", self.integrated)
        self.git("update-ref", "refs/heads/historical", self.base)
        clone = self.root / "checkout"
        self.git("clone", "--no-local", "--branch", "historical", str(self.root), str(clone))
        self.assertEqual("false", subprocess.check_output(
            ["git", "-C", str(clone), "rev-parse", "--is-shallow-repository"], text=True).strip())
        subprocess.run(["git", "-C", str(clone), "merge-base", "--is-ancestor",
                        self.issue_head, self.integrated], check=True)
        workflow = (ROOT / ".github/workflows/ci-bootstrap.yml").read_text(encoding="utf-8")
        self.assertIn("path: candidate", workflow)
        self.assertIn("fetch-depth: 0", workflow)
        self.assertIn('--base-sha "$BASE_SHA"', (ROOT / "ci/verify.sh").read_text(encoding="utf-8"))

    def test_new_base_and_comment_preserve_existing_exact_head_approval(self):
        pr = {"number": 48, "user": {"login": "Hussamwaleed15"},
              "base": {"ref": "main", "sha": self.bridge_merge}, "head": {"sha": APPROVED}}
        identity = scope_authorization.event_identity(pr)
        event = self.write_json("event.json", {"pull_request": pr})
        context = self.write_json("scope.json", {
            "authorization_evidence_version": 2, "event": identity,
            "pr": {**identity, "title": "Hussam_#8", "labels": ["scope:issue-8"],
                   "requested_reviewers": []},
            "scopes": ["issue-8"],
            "issues": [{"number": 8, "state": "open", "assignees": ["Hussamwaleed15"],
                        "title": self.policy["scopes"]["issue-8"]["issue_title"]}],
            "reviews": [
                {"id": 1, "reviewer": "ahmedtaha808", "state": "APPROVED", "commit_id": APPROVED},
                {"id": 2, "reviewer": "ahmedtaha808", "state": "COMMENTED", "commit_id": APPROVED},
            ],
        })
        scope_authorization.verify(self.trusted_policy, event, context)
