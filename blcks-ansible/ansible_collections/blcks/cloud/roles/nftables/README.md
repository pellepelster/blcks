# blcks.cloud.nftables

Filters what reaches a blcks-managed host. The input chain has a drop policy: the
host answers on the ports this role is told to keep, and on nothing else.

The cloud firewall in front of the machine filters the public interface only. It
does not see the private network of the environment, and it does not see the
container bridges. This role is the second layer, and it is the only one that
sees those two.

## What it changes

Without it the host has no packet filter of its own: the input policy is accept,
and every service that binds `0.0.0.0` answers on the private network and on
every container bridge. The database is such a service.

The role writes one table, `inet blcks`, whose input chain keeps:

- the loopback, and the replies to connections the host made itself
- icmp, and icmpv6, which IPv6 needs for neighbour discovery and the path mtu
- the dhcp client, which holds the addresses of both interfaces
- `nftables_public_tcp_ports` and `nftables_public_udp_ports`, from anywhere
- port 53 from `nftables_container_networks`, for the name server on the bridge
- what `nftables_allow_from` names, for one source or one interface each

## What it does not filter

A port that a container publishes is **not** filtered here. Podman sends such a
port to the container with destination NAT (`NETAVARK-HOSTPORT-DNAT`), so the
packet passes the forward hook and never reaches the input chain. On the
controller that is 80 and 443, which caddy publishes. The cloud firewall stays
the control for them.

They are named in the playbook all the same, so a listener that binds the host
itself on those ports is not refused without anybody seeing why.

The role writes no forward chain and no output chain. Netavark owns the forward
hook; a second chain with a drop policy there refuses what netavark accepted, and
the containers lose the network.

## Beside the table of podman

Podman writes its rules into `inet netavark`. Both tables are read on every
packet, and a packet passes only when every chain lets it through. Two
consequences:

- The role must keep what the containers need from the host. Port 53 to
  aardvark-dns is the one that is easy to miss: the containers cannot resolve
  each other without it.
- Nothing may flush the ruleset. The ruleset file adds the table, deletes it and
  writes it again, which nft applies as one transaction on this table alone.

## Its own unit

The role installs `blcks-nftables.service` and leaves the packaged
`nftables.service` as it is. The packaged unit runs `nft flush ruleset` when it
stops, which takes the rules of netavark with it and leaves the containers
without a network. `blcks-nftables.service` deletes its own table instead.

The unit is enabled, so the rules are in place before the network is after a
reboot. A changed ruleset is applied with a reload, never a restart: a restart
stops the unit first and leaves the host unfiltered until the start comes back.

## Not locking the machine out

The machine is reachable over ssh alone, so:

- the role asserts the ssh port is one of the public tcp ports
- the ruleset is validated with `nft -c` before it replaces the running one
- the chain accepts established connections first, so the connection the run is
  made over survives the rule that would otherwise refuse it

## Variables

See [meta/argument_specs.yml](meta/argument_specs.yml).

## Example

```yaml
- hosts: all
  roles:
    - role: blcks.cloud.nftables
      vars:
        nftables_public_tcp_ports: [22, 80, 443]
        nftables_public_udp_ports: [443]
        nftables_container_networks: ["10.88.0.0/16", "10.89.0.0/24"]
        nftables_allow_from:
          - source: "10.89.0.0/24"
            tcp: [5432]
```
