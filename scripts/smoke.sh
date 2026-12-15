#!/usr/bin/env bash
# Checklist: health, create, replay, conflict, then poll until settled or failed.
# cast runs only when the worker stored a real tx hash.
set -euo pipefail

export PATH="${HOME}/.foundry/bin:${PATH}"

base="${BASE:-http://127.0.0.1:${PORT:-8080}}"
token="${TOKEN:?set TOKEN to the lab token, or any 0x address while the stub is on}"
to="${TO:?set TO to the recipient address}"
amount="${AMOUNT:-1000}"

if ! command -v jq >/dev/null 2>&1; then
    echo "jq is required" >&2
    exit 1
fi

if [[ -r /proc/sys/kernel/random/uuid ]]; then
    key="$(cat /proc/sys/kernel/random/uuid)"
else
    key="$(uuidgen)"
fi

body="$(jq -nc --arg amount "$amount" --arg token "$token" --arg to "$to" \
    '{amount:$amount,token:$token,to:$to}')"
other="$(jq -nc --arg amount "${amount}1" --arg token "$token" --arg to "$to" \
    '{amount:$amount,token:$token,to:$to}')"

echo "GET /health"
curl -fsS "$base/health"
echo

post() {
    local payload="$1" output="$2"
    curl -sS -o "$output" -w "%{http_code}" -X POST "$base/withdrawals" \
        -H "content-type: application/json" \
        -H "Idempotency-Key: $key" \
        -d "$payload"
}

echo "POST create"
code="$(post "$body" /tmp/efl-body.json)"
echo "status $code"
cat /tmp/efl-body.json
echo
[[ "$code" == "201" ]]

created="$(jq -r .id /tmp/efl-body.json)"

echo "POST replay"
code="$(post "$body" /tmp/efl-replay.json)"
echo "status $code"
[[ "$code" == "200" ]]
[[ "$(jq -r .id /tmp/efl-replay.json)" == "$created" ]]

echo "POST conflict"
code="$(post "$other" /tmp/efl-conflict.json)"
echo "status $code"
cat /tmp/efl-conflict.json
echo
[[ "$code" == "422" ]]

echo "GET /withdrawals/$created"
status="accepted"
tx=""
for _ in $(seq 1 20); do
    curl -fsS "$base/withdrawals/$created" | tee /tmp/efl-get.json
    echo
    status="$(jq -r .status /tmp/efl-get.json)"
    tx="$(jq -r .tx_hash /tmp/efl-get.json)"
    if [[ "$status" == "settled" || "$status" == "failed" ]]; then
        break
    fi
    sleep 2
done

if [[ "$status" != "settled" ]]; then
    echo "withdrawal $created finished as $status" >&2
    exit 1
fi

if [[ "$tx" == stub:* ]]; then
    echo "stub settlement: $tx"
    exit 0
fi

if [[ -n "${ETH_RPC_URL:-}" && -n "${VAULT_ADDRESS:-}" && "$tx" == 0x* ]]; then
    hash="$(cast keccak "$key")"
    echo "cast tx $tx"
    cast tx "$tx" --rpc-url "$ETH_RPC_URL"
    echo "used($hash)"
    cast call "$VAULT_ADDRESS" "used(bytes32)(bool)" "$hash" --rpc-url "$ETH_RPC_URL"
fi
