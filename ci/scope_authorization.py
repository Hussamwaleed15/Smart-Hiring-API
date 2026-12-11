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
        "author": pr.get("user", {}).get("login"),
        "title": pr.get("title"),
        "base": pr.get("base", {}).get("ref"),
        "requested_reviewers": sorted(
            reviewer.get("login") for reviewer in pr.get("requested_reviewers", [])
            if isinstance(reviewer, dict) and reviewer.get("login")
        ),
        "labels": sorted(
            label.get("name") for label in pr.get("labels", [])
            if isinstance(label, dict) and label.get("name")
        ),
    }


def fetch_issue(repository: str, number: int) -> dict:
    token = os.environ.get("GITHUB_TOKEN")
    if not token:
        fail("GITHUB_TOKEN is required only for trusted issue lookup")
    request = urllib.request.Request(
        f"https://api.github.com/repos/{repository}/issues/{number}",
        headers={
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {token}",
            "User-Agent": "smart-hiring-trusted-ci",
            "X-GitHub-Api-Version": "2022-11-28",
        },
    )
    with urllib.request.urlopen(request, timeout=20) as response:
        issue = json.load(response)
    return {
        "number": issue.get("number"),
        "title": issue.get("title"),
        "state": issue.get("state"),
        "assignees": sorted(item.get("login") for item in issue.get("assignees", [])
                            if item.get("login")),
    }


def fetch(policy_path: str, event_path: str, repository: str, output_path: str) -> None:
    policy = load(policy_path)
    event = load(event_path)
    pr = pull_request(event)
    scopes = scope_names(policy, pr)
    context = {
        "authorization_evidence_version": 1,
        "repository": repository,
        "pr": pr_identity(pr),
        "scopes": scopes,
        "issues": [fetch_issue(repository, policy["scopes"][scope]["issue_number"])
                   for scope in scopes],
    }
    output = Path(output_path)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(context, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(json.dumps(context, sort_keys=True))


def verify(policy_path: str, event_path: str, context_path: str) -> None:
    policy = load(policy_path)
    event = load(event_path)
    context = load(context_path)
    pr = pull_request(event)
    scopes = scope_names(policy, pr)
    if context.get("authorization_evidence_version") != 1:
        fail("Missing trusted scope-authorization evidence")
    if context.get("scopes") != scopes or context.get("pr") != pr_identity(pr):
        fail("Scope evidence does not match the immutable pull-request event")
    issues = {issue.get("number"): issue for issue in context.get("issues", [])}
    for scope in scopes:
        definition = policy["scopes"][scope]
        identity = pr_identity(pr)
        if identity["author"] != definition["owner"]:
            fail(f"PR author is not the trusted scope owner for {scope}")
        if identity["title"] != definition["expected_pr_title"]:
            fail(f"PR title does not match trusted scope {scope}")
        if identity["base"] not in definition["expected_bases"]:
            fail(f"PR base does not match trusted scope {scope}")
        if definition["reviewer"] not in identity["requested_reviewers"]:
            fail(f"Required reviewer is not requested for {scope}")
        issue = issues.get(definition["issue_number"])
        if not issue:
            fail(f"Missing live issue evidence for {scope}")
        if issue.get("state") != "open" or issue.get("title") != definition["issue_title"]:
            fail(f"Live issue state/title does not authorize {scope}")
        if definition["owner"] not in issue.get("assignees", []):
            fail(f"Trusted scope owner is not assigned to issue for {scope}")
    if len(context.get("issues", [])) != len(scopes):
        fail("Unexpected issue authorization evidence")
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
