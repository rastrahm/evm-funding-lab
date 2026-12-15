#!/usr/bin/env bash
# Deploy LabToken and LabVault. Prints token, vault, and chain id.
# Does not run unless ETH_RPC_URL and SIGNER_PRIVATE_KEY are set.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
export PATH="${HOME}/.foundry/bin:${PATH}"

if [[ -z "${ETH_RPC_URL:-}" || -z "${SIGNER_PRIVATE_KEY:-}" ]]; then
    echo "ETH_RPC_URL and SIGNER_PRIVATE_KEY are required. Without them the Java process keeps the stub." >&2
    exit 1
fi

chain="$(cast chain-id --rpc-url "$ETH_RPC_URL")"
case "$chain" in
    1|10|56|137|8453|42161|43114)
        echo "chain id ${chain} is mainnet; this lab stays on a testnet" >&2
        exit 1
        ;;
esac

cd "$root/contracts"
forge script script/Deploy.sol:DeployScript --rpc-url "$ETH_RPC_URL" --broadcast

cat <<EOF

Copy the logged vault into VAULT_ADDRESS and set CHAIN_ID=${chain}.
The POST body field token is the logged token address, not the vault.
Restart evm-funding-lab.service after changing .env.
EOF
