import importlib.util
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]


def module(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    loaded = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(loaded)
    return loaded


route_policy = module("route_policy", ROOT / "ci/route_policy.py")
scope_authorization = module("scope_authorization", ROOT / "ci/scope_authorization.py")
verify = module("verify", ROOT / "ci/verify.py")


class RoutePolicyTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.directory = Path(self.temp.name)
        self.policy = ROOT / "ci/policy/routes.json"

    def tearDown(self):
        self.temp.cleanup()

    def inventory(self, routes=(), unsupported=()):
        path = self.directory / "inventory.json"
        path.write_text(json.dumps({
            "trusted_evidence_version": 1,
            "routes": list(routes),
            "unsupported_registrations": list(unsupported),
        }), encoding="utf-8")
        return path

    def run_policy(self, routes=(), labels="", unsupported=()):
        output = self.directory / "result.json"
        route_policy.verify(self.policy, self.inventory(routes, unsupported), labels, output)
        return json.loads(output.read_text(encoding="utf-8"))

    def test_existing_skeleton_and_historical_branch_are_accepted(self):
        result = self.run_policy()
        self.assertEqual("skeleton-v1", result["matched_profile"])
        self.assertIn("skeletonDeclaresNoHttpRoutes", " ".join(result["mandatory_tests"]))

    def test_authorized_create_job_route_is_accepted_and_required(self):
        result = self.run_policy(
            [{"method": "POST", "path": "/api/v1/jobs"}], "scope:issue-8")
        self.assertEqual(["jobs.create"], result["authorized_route_ids"])
        self.assertEqual(["issue-8"], result["scopes"])
        self.assertTrue(result["trusted_tests"])
        self.assertNotIn("skeletonDeclaresNoHttpRoutes", " ".join(result["mandatory_tests"]))

    def test_unauthorized_route_and_method_are_rejected(self):
        cases = [
            [{"method": "GET", "path": "/api/v1/jobs"}],
            [{"method": "POST", "path": "/api/v1/jobs"},
             {"method": "GET", "path": "/api/v1/jobs"}],
        ]
        for routes in cases:
            with self.subTest(routes=routes), self.assertRaises(SystemExit):
                self.run_policy(routes, "scope:issue-8")

    def test_missing_required_route_cannot_fall_back_to_skeleton(self):
        with self.assertRaises(SystemExit):
            self.run_policy([], "scope:issue-8")

    def test_unscoped_route_cannot_self_authorize(self):
        with self.assertRaises(SystemExit):
            self.run_policy([{"method": "POST", "path": "/api/v1/jobs"}], "")

    def test_functional_or_unsupported_registration_is_rejected(self):
        with self.assertRaises(SystemExit):
            self.run_policy(
                [{"method": "POST", "path": "/api/v1/jobs"}],
                "scope:issue-8", ["functional-router-bean:routes"])

    def test_missing_trusted_evidence_is_rejected(self):
        missing = self.directory / "missing.json"
        with self.assertRaises(SystemExit):
            route_policy.verify(self.policy, missing, "", self.directory / "out.json")

    def test_candidate_policy_modification_is_not_authoritative(self):
        candidate_policy = self.directory / "candidate-policy.json"
        altered = json.loads(self.policy.read_text(encoding="utf-8"))
        altered["profiles"]["skeleton-v1"]["routes"] = ["jobs.list"]
        candidate_policy.write_text(json.dumps(altered), encoding="utf-8")
        with self.assertRaises(SystemExit):
            route_policy.verify(
                self.policy,
                self.inventory([{"method": "GET", "path": "/api/v1/jobs"}]),
                "",
                self.directory / "out.json")


class ScopeAuthorizationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.directory = Path(self.temp.name)
        self.policy = ROOT / "ci/policy/routes.json"

    def tearDown(self):
        self.temp.cleanup()

    def event(self, scopes=("issue-8",), author="Hussamwaleed15",
              title="Hussam_#8", base="main", reviewer="ahmedtaha808",
              head_sha="a" * 40):
        event = {
            "number": 8,
            "pull_request": {
                "number": 8,
                "user": {"login": author},
                "title": title,
                "base": {"ref": base, "sha": "b" * 40},
                "head": {"sha": head_sha},
                "requested_reviewers": [{"login": reviewer}] if reviewer else [],
                "labels": [{"name": f"scope:{scope}"} for scope in scopes],
            }
        }
        path = self.directory / "event.json"
        path.write_text(json.dumps(event), encoding="utf-8")
        return path, event

    def context(self, event, *, assignee="Hussamwaleed15", state="open", reviews=()):
        pr = event["pull_request"]
        path = self.directory / "context.json"
        path.write_text(json.dumps({
            "authorization_evidence_version": 2,
            "repository": "Hussamwaleed15/Smart-Hiring-API",
            "event": scope_authorization.event_identity(pr),
            "pr": scope_authorization.pr_identity(pr),
            "scopes": scope_authorization.scope_names(
                json.loads(self.policy.read_text(encoding="utf-8")), pr),
            "issues": [{
                "number": 8,
                "title": "M2-T02 — Create Job and Input Validation",
                "state": state,
                "assignees": [assignee] if assignee else [],
            }],
            "reviews": list(reviews),
        }), encoding="utf-8")
        return path

    def test_requested_designated_reviewer_authorizes_ci_execution(self):
        event_path, event = self.event()
        scope_authorization.verify(self.policy, event_path, self.context(event))

    def test_current_head_designated_approval_survives_request_removal(self):
        event_path, event = self.event(reviewer=None)
        reviews = [{"id": 1, "reviewer": "ahmedtaha808", "state": "APPROVED",
                    "commit_id": "a" * 40, "submitted_at": "2026-12-12T10:00:00Z"}]
        scope_authorization.verify(self.policy, event_path, self.context(event, reviews=reviews))

    def test_stale_dismissed_unrelated_and_missing_approval_fail(self):
        cases = [
            [{"id": 1, "reviewer": "ahmedtaha808", "state": "APPROVED",
              "commit_id": "c" * 40, "submitted_at": "2026-12-12T10:00:00Z"}],
            [{"id": 1, "reviewer": "ahmedtaha808", "state": "APPROVED",
              "commit_id": "a" * 40, "submitted_at": "2026-12-12T09:00:00Z"},
             {"id": 2, "reviewer": "ahmedtaha808", "state": "DISMISSED",
              "commit_id": "a" * 40, "submitted_at": "2026-12-12T10:00:00Z"}],
            [{"id": 1, "reviewer": "other-reviewer", "state": "APPROVED",
              "commit_id": "a" * 40, "submitted_at": "2026-12-12T10:00:00Z"}],
            [],
        ]
        for reviews in cases:
            with self.subTest(reviews=reviews):
                event_path, event = self.event(reviewer=None)
                with self.assertRaises(SystemExit):
                    scope_authorization.verify(
                        self.policy, event_path, self.context(event, reviews=reviews))

    def test_live_pr_identity_cannot_drift_from_event(self):
        event_path, event = self.event()
        context = self.context(event)
        evidence = json.loads(context.read_text(encoding="utf-8"))
        evidence["pr"]["head_sha"] = "c" * 40
        context.write_text(json.dumps(evidence), encoding="utf-8")
        with self.assertRaises(SystemExit):
            scope_authorization.verify(self.policy, event_path, context)

    def test_label_alone_wrong_author_or_assignee_cannot_authorize(self):
        cases = [
            (dict(author="Mahmoudelsa7ed"), {}),
            ({}, dict(assignee="Mahmoudelsa7ed")),
        ]
        for event_args, context_args in cases:
            with self.subTest(event_args=event_args, context_args=context_args):
                event_path, event = self.event(**event_args)
                with self.assertRaises(SystemExit):
                    scope_authorization.verify(
                        self.policy, event_path, self.context(event, **context_args))

    def test_unknown_multiple_missing_and_tampered_authorization_fail(self):
        policy = json.loads(self.policy.read_text(encoding="utf-8"))
        for scopes in [("not-approved",), ("issue-8", "not-approved")]:
            with self.subTest(scopes=scopes):
                _, event = self.event(scopes=scopes)
                with self.assertRaises(SystemExit):
                    scope_authorization.scope_names(policy, event["pull_request"])
        event_path, event = self.event()
        missing = self.directory / "missing.json"
        with self.assertRaises(SystemExit):
            scope_authorization.verify(self.policy, event_path, missing)
        context = self.context(event)
        altered = json.loads(context.read_text(encoding="utf-8"))
        altered["pr"]["author"] = "Hussamwaleed15"
        altered["issues"][0]["assignees"] = ["Hussamwaleed15"]
        altered["scopes"] = []
        context.write_text(json.dumps(altered), encoding="utf-8")
        with self.assertRaises(SystemExit):
            scope_authorization.verify(self.policy, event_path, context)

    def test_empty_scope_is_valid_but_cannot_authorize_a_route(self):
        event_path, event = self.event(scopes=(), author="any-writer", title="infra")
        context = self.directory / "empty-context.json"
        context.write_text(json.dumps({
            "authorization_evidence_version": 2,
            "repository": "Hussamwaleed15/Smart-Hiring-API",
            "event": scope_authorization.event_identity(event["pull_request"]),
            "pr": scope_authorization.pr_identity(event["pull_request"]),
            "scopes": [],
            "issues": [],
            "reviews": [],
        }), encoding="utf-8")
        scope_authorization.verify(self.policy, event_path, context)
        with self.assertRaises(SystemExit):
            route_policy.verify(
                self.policy,
                self.directory / "missing-route-evidence.json",
                "scope:issue-8",
                self.directory / "out.json")


class JunitEvidenceTests(unittest.TestCase):
    REQUIRED = "example.RequiredTests#requiredCase"

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.directory = Path(self.temp.name)
        self.reports = self.directory / "reports"
        self.reports.mkdir()
        self.policy = self.directory / "policy-result.json"
        self.policy.write_text(json.dumps({
            "mandatory_tests": [self.REQUIRED],
            "trusted_tests": [],
        }), encoding="utf-8")

    def tearDown(self):
        self.temp.cleanup()

    def report(self, name="requiredCase", failures=0, errors=0, skipped=0,
               declared_tests=1, child=None):
        suite = ET.Element("testsuite", tests=str(declared_tests), failures=str(failures),
                           errors=str(errors), skipped=str(skipped))
        case = ET.SubElement(suite, "testcase", classname="example.RequiredTests", name=name)
        if child:
            ET.SubElement(case, child)
        ET.ElementTree(suite).write(self.reports / "TEST-example.RequiredTests.xml",
                                    encoding="utf-8", xml_declaration=True)

    def test_valid_required_evidence_passes(self):
        self.report()
        verify.junit(self.reports, self.policy)

    def test_fabricated_well_formed_xml_is_a_documented_residual_limitation(self):
        # The parser can prove consistency, identity and outcomes, but not which process authored the XML.
        self.report()
        verify.junit(self.reports, self.policy)

    def test_missing_renamed_skipped_failed_zero_and_inconsistent_evidence_fail(self):
        variants = [
            ("missing", None),
            ("renamed", dict(name="renamedCase")),
            ("skipped", dict(skipped=1, child="skipped")),
            ("failed", dict(failures=1, child="failure")),
            ("zero", dict(declared_tests=0)),
            ("inconsistent", dict(declared_tests=2)),
        ]
        for label, arguments in variants:
            with self.subTest(label=label):
                shutil.rmtree(self.reports)
                self.reports.mkdir()
                if arguments is not None:
                    self.report(**arguments)
                with self.assertRaises((SystemExit, ValueError)):
                    verify.junit(self.reports, self.policy)


class IdentityAndContractTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.directory = Path(self.temp.name)

    def tearDown(self):
        self.temp.cleanup()

    def git(self, *args):
        return subprocess.check_output(["git", "-C", str(self.directory), *args],
                                       text=True).strip()

    def test_head_identity_and_merge_parents_fail_closed(self):
        self.git("init")
        self.git("config", "user.email", "ci@example.invalid")
        self.git("config", "user.name", "CI")
        (self.directory / "file.txt").write_text("base\n", encoding="utf-8")
        self.git("add", "file.txt")
        self.git("commit", "-m", "base")
        base = self.git("rev-parse", "HEAD")
        self.git("switch", "-c", "feature")
        (self.directory / "feature.txt").write_text("feature\n", encoding="utf-8")
        self.git("add", "feature.txt")
        self.git("commit", "-m", "feature")
        head = self.git("rev-parse", "HEAD")
        evidence = self.directory / "identity.txt"
        verify.snapshot(str(self.directory), "head", head, base, "", evidence)
        with self.assertRaises(SystemExit):
            verify.snapshot(str(self.directory), "head", "0" * 40, base, "", evidence)
        self.git("switch", "--detach", base)
        self.git("merge", "--no-ff", "--no-edit", head)
        merge = self.git("rev-parse", "HEAD")
        verify.snapshot(str(self.directory), "merge", head, base, merge, evidence)
        with self.assertRaises(SystemExit):
            verify.snapshot(str(self.directory), "merge", base, head, merge, evidence)

    def test_contract_modification_is_rejected(self):
        self.git("init")
        self.git("config", "user.email", "ci@example.invalid")
        self.git("config", "user.name", "CI")
        contract = self.directory / "docs/API_CONTRACT.md"
        contract.parent.mkdir()
        contract.write_bytes((ROOT / "docs/API_CONTRACT.md").read_bytes())
        self.git("add", ".")
        self.git("commit", "-m", "contract")
        base = self.git("rev-parse", "HEAD")
        contract.write_text(contract.read_text(encoding="utf-8") + "\nchanged\n", encoding="utf-8")
        self.git("add", ".")
        self.git("commit", "-m", "tamper")
        previous = Path.cwd()
        os.chdir(self.directory)
        try:
            with self.assertRaises(SystemExit):
                verify.tree(base)
        finally:
            os.chdir(previous)


class SourceScanTests(unittest.TestCase):
    def test_functional_router_source_is_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "src/main/java/example/Routes.java"
            source.parent.mkdir(parents=True)
            source.write_text("class Routes { RouterFunction<?> routes; }", encoding="utf-8")
            result = subprocess.run([
                sys.executable, str(ROOT / "ci/route_source_scan.py"),
                str(root), str(root / "evidence.json")
            ], capture_output=True, text=True)
            self.assertNotEqual(0, result.returncode)


if __name__ == "__main__":
    unittest.main()
