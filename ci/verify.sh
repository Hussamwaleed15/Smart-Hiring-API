#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")" && pwd)
candidate=$1
state=$2
evidence=$3
mkdir -p "$evidence"
cd "$candidate"
actual=$(git rev-parse HEAD)
case "$state" in
  head) [[ "$actual" == "$HEAD_SHA" ]];;
  merge) [[ "$actual" == "$MERGE_SHA" ]]
         [[ "$(git show -s --format=%P HEAD)" == "$BASE_SHA $HEAD_SHA" ]];;
  *) exit 2;;
esac
printf 'state=%s\nhead=%s\nbase=%s\nactual=%s\ntree=%s\n' "$state" "$HEAD_SHA" "$BASE_SHA" "$actual" "$(git rev-parse HEAD^{tree})" | tee "$evidence/identity.txt"
git diff --check "$BASE_SHA...HEAD"
python3 "$root/verify.py" tree "$BASE_SHA"
if [[ -n $(git ls-files 'src/main/java/**' 'build.gradle.kts' 'pom.xml') || "$PR_NUMBER" == 38 ]]; then
  python3 "$root/verify.py" wrapper
  java -version 2>&1 | tee "$evidence/java.txt"
  bash ./gradlew --version | tee "$evidence/gradle.txt"
  grep -Eq '^Gradle 8[.]14[.]3$' "$evidence/gradle.txt"
  grep -Eq '^Launcher JVM:[[:space:]]+21([.]|[[:space:]])' "$evidence/gradle.txt"
  build_status=0
  bash ./gradlew clean build --no-daemon --console=plain 2>&1 | tee "$evidence/build.txt" || build_status=$?
  if [[ -d build/test-results/test ]]; then
    cp -r build/test-results/test "$evidence/junit-xml"
  fi
  [[ "$build_status" == 0 ]]
  python3 "$root/verify.py" junit build/test-results/test | tee "$evidence/junit.txt"
else
  echo 'Backend suite: not applicable to this tree'
fi
if [[ -n $(git ls-files 'src/main/resources/db/migration/**' 'src/test/resources/db/**') || "$PR_NUMBER" == 37 ]]; then
  python3 "$root/verify.py" migrations
  bash "$root/database.sh" "$evidence"
else
  echo 'Database suite: not applicable to this tree'
fi
