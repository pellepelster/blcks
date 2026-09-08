# docker_quadlet

Deploys container images as systemd services using [podman
quadlets](https://docs.podman.io/en/latest/markdown/podman-systemd.unit.5.html).

For every entry in `docker_quadlet_containers` the role writes an
`/etc/containers/systemd/<name>.container` unit, reloads systemd so podman's
generator turns it into a `<name>.service`, pulls the image and starts the
service. `WantedBy=multi-user.target` in the generated unit is what starts the
container on boot - the service itself is generated at boot, so it is never
`systemctl enable`d.

The unit carries the container environment as `Environment=` lines, secrets
included, so the role writes it with mode `0600`: the generator reads it as
root, and no other account on the host can read it. The registry auth file
(see below) has the same mode. The `.network` unit carries no secret and stays
`0644`.

**Requires podman 4.4 or later**, which in practice means Debian 13 or newer:
Debian 12 ships podman 4.3, which has no quadlet generator, and the role fails
with an explicit message rather than writing units nothing will ever read.

Images are pulled by the role rather than on first start, so a registry problem
surfaces as a failed task instead of a service that never comes up. With
`docker_quadlet_pull_always` the role also restarts containers whose image
changed under an unchanged tag (e.g. a moved `latest`); otherwise the newer
image sits idle until something else restarts the service.

## Container privileges

By default a container runs as uid and gid 10000 with every capability dropped
and no way to gain one back (`no-new-privileges`). Nothing here needs to be root
inside the container, and root inside a rootful podman container is one
namespace away from root on the host.

The account is numeric on purpose: `User=` needs an account that exists inside
the image, and most images carry none but root. 10000 is the account the images
blcks builds create (`blcks-base-image`), and the number the bind mounted
directories on the host are owned by. **A directory bind mounted into a
container has to be owned by that uid**, or the container cannot write it - the
role does not chown anything, the role that owns the directory does.

One uid for every container is what makes the mounts they share work: the
controller writes the tenant directories caddy serves, and caddy writes the
access log the log shipper reads. Caddy creates that log file `0600`, so a
shipper running as any other account could not read it.

Per container, `user` overrides the account, `capabilities` adds capabilities
back after the drop, and `read_only` mounts the container's own filesystem read
only, with `tmpfs` for the paths it still writes.

Two things to know before hardening a container:

- **A binary carrying a file capability will not start once that capability is
  outside the capability set.** `caddy` has `cap_net_bind_service=ep`, and with
  `DropCapability=ALL` alone the container dies with
  `exec /usr/bin/caddy: operation not permitted` - not a bind error later, a
  failure to `exec` at all. `capabilities: [NET_BIND_SERVICE]` is what fixes it.
  `no-new-privileges` is not the cause and can stay on.
- **An image whose files belong to group 0 needs group 0.** Keycloak's image
  owns `/opt/keycloak` as `1000:0` with group write, so it runs as `10000:0`.

## Shared network

Set `docker_quadlet_network` and the role writes a `<name>.network` quadlet
unit and puts every container on that network, so the containers resolve each
other by container name (podman's default bridge has no DNS, which is why a
named network is needed). A container's own `network` key overrides this for
that container. Ports only need to be published for traffic that really enters
from outside the host.

`docker_quadlet_network_subnet` pins the range of that network. Podman otherwise
takes the first free one, so the addresses depend on what was created before.
Pin it where something else names the range - the packet filter of the host
(`blcks.cloud.nftables`) opens the port of the database to the subnet the
containers are on. Podman reads the subnet when it creates the network; an
existing network keeps the one it has.

## Private images (ECR)

Set `docker_quadlet_ecr_registries` and the role installs
`amazon-ecr-credential-helper` and points podman at it through a static auth
file. The helper mints an authorization token per pull from the configured
credentials, so nothing on the host expires and the role stays idempotent - a
stored token would be rewritten on every run and go stale after 12 hours.

With `docker_quadlet_ecr_role_arn` set the credentials only need
`sts:AssumeRole`; the pull permissions live on the assumed role.

Every generated unit references the auth file with `AuthFile=` and carries the
AWS file locations as `Environment=`, because a system service has no `$HOME`
and would otherwise find no credentials when it has to pull at boot.

See `meta/argument_specs.yml` for all variables.

## Example playbook

```yaml
- hosts: all
  roles:
    - role: blcks.cloud.docker_quadlet
      vars:
        docker_quadlet_containers:
          - name: whoami
            image: docker.io/traefik/whoami:v1.10.4
            ports:
              - "8080:80"
            environment:
              WHOAMI_NAME: demo
```
