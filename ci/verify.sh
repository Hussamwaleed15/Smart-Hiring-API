#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")" && pwd)
candidate=$1
state=$2
evidence=$3
mkdir -p "$evidence"
context=${SCOPE_AUTHORIZATION_FILE:?SCOPE_AUTHORIZATION_FILE is required}
context_hash=$(sha256sum "$context" | awk '{print $1}')
labels=$(python3 "$root/scope_authorization.py" verify "$root/policy/routes.json" \
  "$GITHUB_EVENT_PATH" "$context")
unset GITHUB_TOKEN GH_TOKEN SCOPE_AUTHORIZATION_FILE
python3 -m unittest discover -s "$root/tests" -v 2>&1 | tee "$evidence/ci-policy-tests.txt"
cd "$candidate"
python3 "$root/verify.py" snapshot "$PWD" "$state" "$HEAD_SHA" "$BASE_SHA" "$MERGE_SHA" \
  "$evidence/identity.txt"
git diff --check "$BASE_SHA...HEAD"
python3 "$root/verify.py" tree "$BASE_SHA"
python3 "$root/route_source_scan.py" "$PWD" "$evidence/route-source-scan.json"
has_mappings=$(python3 -c 'import json,sys; print(1 if json.load(open(sys.argv[1]))["mapping_annotations"] else 0)' \
  "$evidence/route-source-scan.json")
backend_applicable=0
if [[ -n $(git ls-files 'src/main/java/**' 'build.gradle.kts' 'pom.xml') || "$PR_NUMBER" == 38 ]]; then
  backend_applicable=1
  python3 "$root/verify.py" wrapper
  java -version 2>&1 | tee "$evidence/java.txt"
  bash ./gradlew --version | tee "$evidence/gradle.txt"
  grep -Eq '^Gradle 8[.]14[.]3$' "$evidence/gradle.txt"
  grep -Eq '^Launcher JVM:[[:space:]]+21([.]|[[:space:]])' "$evidence/gradle.txt"
  build_status=0
  bash ./gradlew clean build --no-daemon --console=plain 2>&1 | tee "$evidence/build.txt" || build_status=$?
  if [[ -d build/test-results/test ]]; then
    cp -r build/test-results/test "$evidence/junit-xml"
    candidate_junit_hash=$(find build/test-results/test -type f -print0 | sort -z | \
      xargs -0 sha256sum | sha256sum | awk '{print $1}')
  fi
  [[ "$build_status" == 0 ]]
else
  echo 'Backend suite: not applicable to this tree'
fi
if [[ "$labels" == *"scope:"* || "$has_mappings" == 1 ]]; then
  export TRUSTED_ROUTE_SOURCE="$root/trusted"
  export TRUSTED_ROUTE_EVIDENCE="$evidence/trusted-routes.json"
  bash ./gradlew -I "$root/trusted-route.init.gradle" trustedRouteTest --no-daemon --console=plain \
    2>&1 | tee "$evidence/trusted-route-build.txt"
  mkdir -p "$evidence/trusted-junit-xml"
  cp build/test-results/trustedRouteTest/TEST-*.xml "$evidence/trusted-junit-xml/"
else
  python3 - "$evidence/trusted-routes.json" <<'PY'
import json, sys
with open(sys.argv[1], "w", encoding="utf-8") as output:
    json.dump({"trusted_evidence_version": 1, "routes": [], "unsupported_registrations": []},
              output, indent=2, sort_keys=True)
PY
fi
python3 "$root/route_policy.py" "$root/policy/routes.json" "$evidence/trusted-routes.json" \
  "$labels" "$evidence/route-policy-result.json" --base-sha "$BASE_SHA" | tee "$evidence/route-policy.txt"
if [[ "$backend_applicable" == 1 ]]; then
  python3 "$root/verify.py" junit build/test-results/test "$evidence/route-policy-result.json" \
    | tee "$evidence/junit.txt"
fi
python3 "$root/verify.py" trusted-junit build/test-results/trustedRouteTest \
  "$evidence/route-policy-result.json" | tee "$evidence/trusted-junit.txt"
if [[ -n $(git ls-files 'src/main/resources/db/migration/**' 'src/test/resources/db/**') || "$PR_NUMBER" == 37 ]]; then
  python3 "$root/verify.py" migrations
  bash "$root/database.sh" "$evidence"
else
  echo 'Database suite: not applicable to this tree'
fi
if [[ -n "${candidate_junit_hash:-}" ]]; then
  current_junit_hash=$(find build/test-results/test -type f -print0 | sort -z | \
    xargs -0 sha256sum | sha256sum | awk '{print $1}')
  [[ "$candidate_junit_hash" == "$current_junit_hash" ]]
fi
echo "$context_hash  $context" | sha256sum -c -
