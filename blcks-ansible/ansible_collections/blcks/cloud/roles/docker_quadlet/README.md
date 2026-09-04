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

## Shared network

Set `docker_quadlet_network` and the role writes a `<name>.network` quadlet
unit and puts every container on that network, so the containers resolve each
other by container name (podman's default bridge has no DNS, which is why a
named network is needed). A container's own `network` key overrides this for
that container. Ports only need to be published for traffic that really enters
from outside the host.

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
