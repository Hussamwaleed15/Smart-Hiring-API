"""Trusted route authorization and mandatory-test policy."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import sys


def fail(message: str) -> None:
    raise SystemExit(message)


def load_json(path: Path):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        fail(f"Invalid or missing trusted JSON evidence {path}: {error}")


def normalize_path(path: str) -> str:
    path = re.sub(r"\{[^{}]+\}", "{}", path)
    path = re.sub(r"/+", "/", path)
    return path if path == "/" else path.rstrip("/")


def route_key(route: dict) -> tuple[str, str]:
    method = route.get("method")
    path = route.get("path")
    if not isinstance(method, str) or not isinstance(path, str):
        fail(f"Malformed route evidence: {route!r}")
    return method.upper(), normalize_path(path)


def selected_scopes(policy: dict, labels: str) -> list[str]:
    prefix = policy["scope_label_prefix"]
    result = []
    for label in filter(None, (item.strip() for item in labels.split(","))):
        if label.startswith(prefix):
            scope = label[len(prefix):]
            if scope not in policy["scopes"]:
                fail(f"Unknown trusted scope label: {label}")
            result.append(scope)
    if len(result) != len(set(result)):
        fail("Duplicate trusted scope label")
    return sorted(result)


def expected_candidates(policy: dict, scopes: list[str]):
    profiles = policy["profiles"]
    if not scopes:
        return [(name, set(profile["routes"])) for name, profile in profiles.items()]
    allowed = set(profiles)
    additions: set[str] = set()
    for scope in scopes:
        definition = policy["scopes"][scope]
        allowed &= set(definition["from_profiles"])
        additions |= set(definition["additions"])
    if not allowed:
        fail(f"No centrally approved base profile for scope combination: {scopes}")
    return [(name, set(profiles[name]["routes"]) | additions) for name in sorted(allowed)]


def verify(policy_path: Path, inventory_path: Path, labels: str, output: Path) -> None:
    policy = load_json(policy_path)
    inventory = load_json(inventory_path)
    if inventory.get("trusted_evidence_version") != 1:
        fail("Missing or incompatible trusted route evidence")
    if inventory.get("unsupported_registrations"):
        fail("Unsupported route registration detected: " + ", ".join(inventory["unsupported_registrations"]))
    observed_keys = {route_key(route) for route in inventory.get("routes", [])}
    catalog = policy["routes"]
    scopes = selected_scopes(policy, labels)
    candidates = expected_candidates(policy, scopes)
    matches = []
    diagnostics = []
    for profile, route_ids in candidates:
        expected_keys = {route_key(catalog[route_id]) for route_id in route_ids}
        if expected_keys == observed_keys:
            matches.append((profile, route_ids))
        else:
            diagnostics.append({
                "profile": profile,
                "missing": sorted(expected_keys - observed_keys),
                "unauthorized": sorted(observed_keys - expected_keys),
            })
    if len(matches) != 1:
        fail("Route inventory does not match exactly one trusted authorization: " + json.dumps(diagnostics))
    profile, route_ids = matches[0]
    mandatory = set(policy["always_mandatory_tests"])
    suites = set()
    if not scopes:
        mandatory.update(policy["profiles"][profile]["mandatory_tests"])
    for scope in scopes:
        mandatory.update(policy["scopes"][scope]["mandatory_tests"])
        suites.update(policy["scopes"][scope].get("suites", []))
    result = {
        "policy_schema_version": policy["schema_version"],
        "matched_profile": profile,
        "scopes": scopes,
        "authorized_route_ids": sorted(route_ids),
        "observed_routes": [{"method": method, "path": path} for method, path in sorted(observed_keys)],
        "mandatory_tests": sorted(mandatory),
        "trusted_tests": sorted(policy["trusted_tests"]) if observed_keys else [],
        "required_suites": sorted(suites),
    }
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(json.dumps(result, sort_keys=True))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("policy", type=Path)
    parser.add_argument("inventory", type=Path)
    parser.add_argument("labels")
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    verify(args.policy, args.inventory, args.labels, args.output)


if __name__ == "__main__":
    main()
