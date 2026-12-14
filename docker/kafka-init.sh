#!/bin/sh
# Creates the topics of topics.csv. Safe to run again: topics that exist are left alone.
set -eu

BOOTSTRAP="${KAFKA_BOOTSTRAP_SERVERS:-kafka:19092}"
TOPICS=/opt/kafka/bin/kafka-topics.sh
CLEAN=/tmp/topics.csv

tr -d '\r' < /kafka/topics.csv | tail -n +2 > "$CLEAN"   # drop the header and any Windows line endings

while IFS=, read -r topic partitions replication retention max_bytes; do
  [ -n "$topic" ] || continue
  echo "topic $topic: $partitions partitions, replication $replication"
  "$TOPICS" --bootstrap-server "$BOOTSTRAP" --create --if-not-exists --topic "$topic" \
    --partitions "$partitions" --replication-factor "$replication" \
    --config "retention.ms=$retention" --config "max.message.bytes=$max_bytes"
done < "$CLEAN"

echo "Topics on the broker:"
"$TOPICS" --bootstrap-server "$BOOTSTRAP" --list
