# blcks.cloud.wireguard

Runs a wireguard server on the machine, so that the connect devices of its tenant can
reach the services that listen there.

Every machine runs its own server, and every one of them uses the same address inside
its tunnel. That is not a collision: a device runs each tunnel in a network stack of its
own, so one device can hold tunnels to many machines and address all of them the same
way.

## Peers

A peer is one connect device. The role gets the whole list on each run and writes it as
it is given, so a device that is no longer in the list is gone from the machine after the
next run.

A changed list is applied with `wg syncconf`, not by restarting the interface. Restarting
would drop every tunnel on it, so adding one device would disconnect everyone else.

Each peer is allowed only its own address. A device may therefore send as itself and as
nothing else.

## Facts

The role gathers no facts. A person is usually waiting on this role - it runs when
somebody connects for the first time - and gathering facts is most of what such a run
would otherwise cost. Nothing here reads a fact, and `TypedRole.gathersFacts` is what
tells the playbook that.

## Variables

See [meta/argument_specs.yml](meta/argument_specs.yml).

## Example

```yaml
- hosts: all
  gather_facts: false
  roles:
    - role: blcks.cloud.wireguard
      wireguard_private_key: "{{ lookup('file', 'server.key') }}"
      wireguard_address: 10.190.0.1/16
      wireguard_peers:
        - name: pelle-laptop
          publicKey: xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=
          address: 10.190.0.2
```
