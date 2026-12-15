#!/usr/bin/env bash
# Evidence for M1-T04: Redis 7.4 auth, private loopback binding, AOF persistence, and restart/down-up recovery.
# Run from the repository root with a running Docker daemon and .env configured.
set -euo pipefail
export MSYS_NO_PATHCONV=1   # stop Git Bash on Windows rewriting container paths

pass() { echo "PASS: $1"; }
fail() { echo "FAIL: $1"; exit 1; }
dc() { docker compose "$@"; }

echo "commit=$(git rev-parse HEAD)"
dc version
dc config --quiet
pass "compose file is valid"

# Negative test: missing REDIS_PASSWORD must fail config validation
if REDIS_PASSWORD= docker compose --env-file /dev/null config --quiet >/dev/null 2>&1; then
  fail "compose accepted empty REDIS_PASSWORD"
else
  pass "missing REDIS_PASSWORD rejected by compose config"
fi

dc up -d --wait redis
pass "redis 7.4 service is healthy"

# Private loopback host binding check
port_map=$(dc port redis 6379 | tr -d '\r')
echo "redis_port_binding=$port_map"
[[ "$port_map" == 127.0.0.1:* ]] || fail "redis host port is not bound to 127.0.0.1 ($port_map)"
pass "redis host port is bound to 127.0.0.1 only"

# Negative auth test 1: unauthenticated PING must fail with NOAUTH
unauth_out=$(dc exec -T -e REDISCLI_AUTH= redis redis-cli -h redis ping 2>&1 || true)
echo "unauth_output=$unauth_out"
echo "$unauth_out" | grep -qi "NOAUTH" || fail "unauthenticated redis-cli was not rejected with NOAUTH"
pass "unauthenticated request rejected with NOAUTH"

# Negative auth test 2: wrong password must fail with WRONGPASS
wrong_out=$(dc exec -T -e REDISCLI_AUTH=wrong-password-check redis redis-cli -h redis ping 2>&1 || true)
echo "wrong_auth_output=$wrong_out"
echo "$wrong_out" | grep -qi "WRONGPASS" || fail "wrong password was not rejected with WRONGPASS"
pass "wrong password rejected with WRONGPASS"

# Positive auth test + AOF configuration verification
[[ $(dc exec -T redis redis-cli -h redis ping | tr -d '\r') == PONG ]] || fail "authenticated redis ping failed"
pass "authenticated redis ping succeeded"

aof_enabled=$(dc exec -T redis redis-cli --raw CONFIG GET appendonly | tr -d '\r' | tail -n 1)
aof_fsync=$(dc exec -T redis redis-cli --raw CONFIG GET appendfsync | tr -d '\r' | tail -n 1)
echo "appendonly=$aof_enabled appendfsync=$aof_fsync"
[[ "$aof_enabled" == "yes" ]] || fail "appendonly is not yes ($aof_enabled)"
[[ "$aof_fsync" == "everysec" ]] || fail "appendfsync is not everysec ($aof_fsync)"
pass "AOF persistence enabled (appendonly=yes, appendfsync=everysec)"

# Persistence across container restart
sentinel_key="m1t04:sentinel:persist"
sentinel_val="survived-$(date +%s)"
dc exec -T redis redis-cli SET "$sentinel_key" "$sentinel_val" >/dev/null
dc restart redis
dc up -d --wait redis
after_restart=$(dc exec -T redis redis-cli --raw GET "$sentinel_key" | tr -d '\r')
[[ "$after_restart" == "$sentinel_val" ]] || fail "sentinel lost across restart ($after_restart)"
pass "Redis AOF data survived container restart"

# Persistence across full compose down / up (named volume redis-data)
dc down
dc up -d --wait redis
after_down_up=$(dc exec -T redis redis-cli --raw GET "$sentinel_key" | tr -d '\r')
[[ "$after_down_up" == "$sentinel_val" ]] || fail "sentinel lost across down/up ($after_down_up)"
pass "Redis AOF data survived compose down/up on named volume redis-data"

# Clean up sentinel
dc exec -T redis redis-cli DEL "$sentinel_key" >/dev/null

dc ps redis
echo "ALL CHECKS PASSED"
