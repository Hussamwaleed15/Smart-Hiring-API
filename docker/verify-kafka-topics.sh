#!/usr/bin/env bash
# Evidence for M1-T03: topics exist as declared in topics.csv, creation is repeatable, auto-creation is off.
# Run from the repository root with a running Docker.
set -euo pipefail
export MSYS_NO_PATHCONV=1   # stop Git Bash on Windows rewriting container paths

pass() { echo "PASS: $1"; }
fail() { echo "FAIL: $1"; exit 1; }
dc() { docker compose "$@"; }
KT=/opt/kafka/bin/kafka-topics.sh
BS=kafka:19092
CSV=src/main/resources/kafka/topics.csv

echo "commit=$(git rev-parse HEAD)"
dc config --quiet
dc up -d --wait kafka
pass "broker is healthy"

dc run --rm -T kafka-init
pass "first kafka-init run created the topics"
dc run --rm -T kafka-init
pass "second kafka-init run succeeded (repeatable)"

while IFS=, read -r topic partitions replication retention max_bytes; do
  [ -n "$topic" ] || continue
  description=$(dc exec -T kafka "$KT" --bootstrap-server "$BS" --describe --topic "$topic" | tr -d '\r')
  actual=$(echo "$description" | sed -n 's/.*PartitionCount: *\([0-9]*\).*/\1/p' | head -1)
  [[ "$actual" == "$partitions" ]] || fail "$topic has $actual partitions, expected $partitions"
  echo "$description" | grep -q "retention.ms=$retention" || fail "$topic retention.ms is not $retention"
  echo "$description" | grep -q "max.message.bytes=$max_bytes" || fail "$topic max.message.bytes is not $max_bytes"
  pass "$topic: $partitions partitions, retention.ms=$retention, max.message.bytes=$max_bytes"
done < <(tail -n +2 "$CSV" | tr -d '\r')

# Negative case: a topic that is not in the catalog must not appear just because someone produced to it.
unknown="no-such-topic-$RANDOM"
echo "x" | dc exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server "$BS" \
  --topic "$unknown" --producer-property max.block.ms=5000 >/dev/null 2>&1 || true
if dc exec -T kafka "$KT" --bootstrap-server "$BS" --list | tr -d '\r' | grep -qx "$unknown"; then
  fail "topic $unknown was auto-created"
fi
pass "unknown topic was not auto-created"

echo "ALL CHECKS PASSED"
