#!/bin/sh
# Prepares the network of a node, and starts it with the given arguments.
set -eu

if [ -n "${GATEWAY:-}" ]; then
    ip route replace default via "$GATEWAY"
fi

if [ -n "${REJECT_INCOMING:-}" ]; then
    nft add table inet firewall
    nft add chain inet firewall input '{ type filter hook input priority 0; }'
    nft add rule inet firewall input tcp dport 8080 ct state new drop
fi

umask 077
config=/run/blcks.yaml

# Copied into the stopped container to change the secret. Does nothing if this was done before.
if [ -f /new-secret ]; then
    new_secret="$(cat /new-secret)"
    printf 'cluster_secret: "%s"\nnew_cluster_secret: "%s"\n' "$SECRET" "$new_secret" >"$config"
    blcks rotate-secret --config "$config" --controller-data-dir /data
    SECRET="$new_secret"
fi

printf 'cluster_secret: "%s"\nadmin_token: "%s"\n' "$SECRET" "$ADMIN_TOKEN" >"$config"
exec env --unset=SECRET --unset=ADMIN_TOKEN \
    blcks --config "$config" --controller-data-dir /data --api 127.0.0.1:9090 --ui "$@"
