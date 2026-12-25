#!/bin/sh
# A typical home router: connections can only be opened from the inside, and get the address of
# the router.
set -eu

public=$(ip -oneline -4 address show | awk -v ip="$PUBLIC_IP" 'index($4, ip "/") == 1 { print $2 }')

nft -f - <<EOF
table ip router {
    chain forward {
        type filter hook forward priority 0; policy drop;
        ct state invalid drop
        ct state established,related accept
        iifname != "$public" oifname "$public" accept
    }
    chain postrouting {
        type nat hook postrouting priority 100;
        oifname "$public" masquerade
    }
}
EOF

echo "router is ready"
trap 'exit 0' TERM
sleep infinity &
wait
