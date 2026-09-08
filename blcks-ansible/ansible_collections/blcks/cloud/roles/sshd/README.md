# blcks.cloud.sshd

Tightens the ssh daemon of a blcks-managed host. Every machine gets this role -
the controller, the logs server and the machines a service runs on - because they
are all reached the same way and are all on the public internet.

## What it changes

The Debian cloud image runs sshd on the defaults of the vendor: passwords are
accepted, all three kinds of forwarding are permitted, one connection gets six
tries and two minutes, and any account may log in. The role replaces that with:

- key-only authentication (`PasswordAuthentication no`,
  `KbdInteractiveAuthentication no`, `PermitEmptyPasswords no`)
- one named list of accounts (`AllowUsers`), the login account alone by default
- no X11 forwarding, no agent forwarding and no port forwarding
- three tries and 30 seconds of grace, instead of six and 120
- a cap on the unauthenticated connections held at once (`MaxStartups`)
- sshd's own rate limit for a source that keeps failing (`PerSourcePenalties`)

Nothing here has a password today, so password guessing cannot succeed on its
own. The point is that it stays that way after somebody, or some package, sets
one.

## The accounts

The account the run connects as is always permitted and is never named by the
caller. The role reloads the daemon over that same connection, so a list without
it would lock the next run out of a machine that is reachable no other way - and
the account is `root` on a hetzner machine and `debian` on a libvirt one, which
no call site should have to know. `sshd_allow_users_extra` names anything that
may log in beside it.

## Port forwarding

`AllowTcpForwarding` is `no` by default, and the two hosts that carry a tunnel set
`local` for themselves in the site playbook. The tooling reaches the keycloak
admin port on the controller and the log store UI on the logs server through
`ssh -L` (`env:<env>:keycloak:tunnel`, `env:<env>:logs:ui`), and both ports are
bound to the loopback of their machine for that reason. `local` keeps those two
working and refuses `ssh -R`, which would let a session publish a listener on the
machine. The machines a service runs on carry no tunnel and keep the `no`.

## How it takes effect

The role writes `/etc/ssh/sshd_config.d/50-blcks.conf`. The file of the vendor
includes that directory in its first line, and sshd keeps the first value it
reads for a keyword, so the drop-in wins over everything below the include. The
role asserts the include is there; without it the file would be written and
nothing would read it.

The drop-in is validated with `sshd -t` before it replaces the running
configuration, because a configuration sshd refuses leaves a machine that is only
reachable over ssh with a daemon that will not start. The daemon is then
reloaded, not restarted, so the connection the run is made over survives.

## Rate limiting

The issue this role answers also asks for `fail2ban` or an nftables rate limit on
port 22. `PerSourcePenalties` does that work inside sshd and needs no host
firewall, which these machines do not have yet. A ban at the packet level stays
open until they do.

## Variables

See [meta/argument_specs.yml](meta/argument_specs.yml).

## Example

```yaml
- hosts: all
  roles:
    - role: blcks.cloud.sshd
      vars:
        sshd_allow_tcp_forwarding: local
```
