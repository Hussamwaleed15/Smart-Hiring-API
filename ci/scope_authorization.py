"""Bind route scopes to trusted policy, live issue ownership and PR identity."""
from __future__ import annotations

import json
import os
from pathlib import Path
import sys
import urllib.request


def fail(message: str) -> None:
    raise SystemExit(message)


def load(path: str | Path):
    try:
        return json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        fail(f"Invalid authorization input {path}: {error}")


def pull_request(event: dict) -> dict:
    pr = event.get("pull_request")
    if not isinstance(pr, dict):
        fail("Scope authorization requires a pull_request event")
    return pr


def scope_names(policy: dict, pr: dict) -> list[str]:
    prefix = policy["scope_label_prefix"]
    labels = sorted({
        label["name"][len(prefix):]
        for label in pr.get("labels", [])
        if isinstance(label, dict)
        and isinstance(label.get("name"), str)
        and label["name"].startswith(prefix)
    })
    unknown = sorted(set(labels) - set(policy["scopes"]))
    if unknown:
        fail(f"Unknown scope authorization: {unknown}")
    approved = {tuple(sorted(item)) for item in policy["scope_combinations"]}
    if tuple(labels) not in approved:
        fail(f"Scope combination is not centrally approved: {labels}")
    return labels


def pr_identity(pr: dict) -> dict:
    return {
        "number": pr.get("number"),
        "author": pr.get("user", {}).get("login"),
        "title": pr.get("title"),
        "base": pr.get("base", {}).get("ref"),
        "base_sha": pr.get("base", {}).get("sha"),
        "head_sha": pr.get("head", {}).get("sha"),
        "requested_reviewers": sorted(
            reviewer.get("login") for reviewer in pr.get("requested_reviewers", [])
            if isinstance(reviewer, dict) and reviewer.get("login")
        ),
        "labels": sorted(
            label.get("name") for label in pr.get("labels", [])
            if isinstance(label, dict) and label.get("name")
        ),
    }


def api_json(repository: str, path: str):
    token = os.environ.get("GITHUB_TOKEN")
    if not token:
        fail("GITHUB_TOKEN is required only for trusted GitHub lookup")
    request = urllib.request.Request(
        f"https://api.github.com/repos/{repository}/{path}",
        headers={
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {token}",
            "User-Agent": "smart-hiring-trusted-ci",
            "X-GitHub-Api-Version": "2022-11-28",
        },
    )
    with urllib.request.urlopen(request, timeout=20) as response:
        return json.load(response)


def fetch_issue(repository: str, number: int) -> dict:
    issue = api_json(repository, f"issues/{number}")
    return {
        "number": issue.get("number"),
        "title": issue.get("title"),
        "state": issue.get("state"),
        "assignees": sorted(item.get("login") for item in issue.get("assignees", [])
                            if item.get("login")),
    }


def api_pages(repository: str, path: str) -> list[dict]:
    items = []
    separator = "&" if "?" in path else "?"
    for page in range(1, 21):
        batch = api_json(repository, f"{path}{separator}per_page=100&page={page}")
        if not isinstance(batch, list):
            fail("Expected paginated GitHub API list")
        items.extend(batch)
        if len(batch) < 100:
            return items
    fail("Review evidence exceeds trusted pagination limit")


def review_evidence(repository: str, number: int) -> list[dict]:
    reviews = api_pages(repository, f"pulls/{number}/reviews")
    return [{
        "id": review.get("id"),
        "reviewer": review.get("user", {}).get("login"),
        "state": review.get("state"),
        "commit_id": review.get("commit_id"),
        "submitted_at": review.get("submitted_at"),
    } for review in reviews]


def event_identity(pr: dict) -> dict:
    return {
        "number": pr.get("number"),
        "author": pr.get("user", {}).get("login"),
        "base": pr.get("base", {}).get("ref"),
        "base_sha": pr.get("base", {}).get("sha"),
        "head_sha": pr.get("head", {}).get("sha"),
    }


def reviewer_authorization(identity: dict, reviews: list[dict], reviewer: str) -> str:
    if reviewer in identity["requested_reviewers"]:
        return "pending_request"
    decisive = [review for review in reviews
                if review.get("reviewer") == reviewer
                and review.get("state") in {"APPROVED", "CHANGES_REQUESTED", "DISMISSED"}]
    decisive.sort(key=lambda item: (item.get("submitted_at") or "", item.get("id") or 0))
    if decisive:
        latest = decisive[-1]
        if latest.get("state") == "APPROVED" and latest.get("commit_id") == identity["head_sha"]:
            return "approved_current_head"
        if latest.get("state") == "APPROVED":
            fail(f"Designated reviewer approval is stale for head {identity['head_sha']}")
        fail(f"Designated reviewer approval is not active: {latest.get('state')}")
    fail("Designated reviewer is neither requested nor approved on the current head")


def fetch(policy_path: str, event_path: str, repository: str, output_path: str) -> None:
    policy = load(policy_path)
    event = load(event_path)
    event_pr = pull_request(event)
    number = event_pr.get("number") or event.get("number")
    if not isinstance(number, int):
        fail("Pull-request number is missing from event")
    live_pr = api_json(repository, f"pulls/{number}")
    if event_identity(live_pr) != event_identity(event_pr):
        fail("Live pull-request head/base identity changed during authorization")
    scopes = scope_names(policy, live_pr)
    context = {
        "authorization_evidence_version": 2,
        "repository": repository,
        "event": event_identity(event_pr),
        "pr": pr_identity(live_pr),
        "scopes": scopes,
        "issues": [fetch_issue(repository, policy["scopes"][scope]["issue_number"])
                   for scope in scopes],
        "reviews": review_evidence(repository, number) if scopes else [],
    }
    output = Path(output_path)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(context, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(json.dumps(context, sort_keys=True))


def verify(policy_path: str, event_path: str, context_path: str) -> None:
    policy = load(policy_path)
    event = load(event_path)
    context = load(context_path)
    event_pr = pull_request(event)
    if context.get("authorization_evidence_version") != 2:
        fail("Missing trusted scope-authorization evidence")
    if context.get("event") != event_identity(event_pr):
        fail("Scope evidence does not match the immutable pull-request identity")
    identity = context.get("pr")
    if not isinstance(identity, dict):
        fail("Missing live pull-request evidence")
    if any(identity.get(field) != context["event"].get(field)
           for field in ("number", "author", "base", "base_sha", "head_sha")):
        fail("Live pull-request evidence does not match event head/base identity")
    scopes = scope_names(policy, {"labels": [{"name": name} for name in identity["labels"]]})
    if context.get("scopes") != scopes:
        fail("Scope evidence does not match live pull-request labels")
    issues = {issue.get("number"): issue for issue in context.get("issues", [])}
    authorizations = {}
    for scope in scopes:
        definition = policy["scopes"][scope]
        if identity["author"] != definition["owner"]:
            fail(f"PR author is not the trusted scope owner for {scope}")
        if identity["title"] != definition["expected_pr_title"]:
            fail(f"PR title does not match trusted scope {scope}")
        if identity["base"] != definition["expected_base"]:
            fail(f"PR base does not match trusted scope {scope}")
        authorizations[scope] = reviewer_authorization(
            identity, context.get("reviews", []), definition["reviewer"])
        issue = issues.get(definition["issue_number"])
        if not issue:
            fail(f"Missing live issue evidence for {scope}")
        if issue.get("state") != "open" or issue.get("title") != definition["issue_title"]:
            fail(f"Live issue state/title does not authorize {scope}")
        if definition["owner"] not in issue.get("assignees", []):
            fail(f"Trusted scope owner is not assigned to issue for {scope}")
    if len(context.get("issues", [])) != len(scopes):
        fail("Unexpected issue authorization evidence")
    if not scopes and context.get("reviews"):
        fail("Unexpected review authorization evidence")
    context["reviewer_authorizations"] = authorizations
    print(",".join(f"{policy['scope_label_prefix']}{scope}" for scope in scopes))


def main() -> None:
    command = sys.argv[1]
    if command == "fetch" and len(sys.argv) == 6:
        fetch(*sys.argv[2:])
    elif command == "verify" and len(sys.argv) == 5:
        verify(*sys.argv[2:])
    else:
        fail("Usage: scope_authorization.py fetch POLICY EVENT REPOSITORY OUTPUT | "
             "verify POLICY EVENT CONTEXT")


if __name__ == "__main__":
    main()
