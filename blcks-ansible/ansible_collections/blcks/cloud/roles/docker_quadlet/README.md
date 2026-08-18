# docker_quadlet

Deploys container images as systemd services using [podman
quadlets](https://docs.podman.io/en/latest/markdown/podman-systemd.unit.5.html).

For every entry in `docker_quadlet_containers` the role writes an
`/etc/containers/systemd/<name>.container` unit, reloads systemd so podman's
generator turns it into a `<name>.service`, pulls the image and starts the
service. `WantedBy=multi-user.target` in the generated unit is what starts the
container on boot - the service itself is generated at boot, so it is never
`systemctl enable`d.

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

## Role variables

| Variable | Default | Description |
| --- | --- | --- |
| `docker_quadlet_containers` | `[]` | Containers to deploy (see below). |
| `docker_quadlet_unit_dir` | `/etc/containers/systemd` | Directory the generator reads units from. |
| `docker_quadlet_restart` | `always` | Default `Restart=` for the generated services. |
| `docker_quadlet_network` | `""` | Shared podman network all containers join; empty disables it. |
| `docker_quadlet_pull_always` | `false` | Restart containers whose image changed under an unchanged tag. |
| `docker_quadlet_ecr_registries` | `[]` | ECR registries to pull from: `{registry, region}` entries. |
| `docker_quadlet_ecr_access_key` | `""` | Access key id for the credential helper. |
| `docker_quadlet_ecr_secret_key` | `""` | Secret access key for the credential helper. |
| `docker_quadlet_ecr_role_arn` | `""` | Role the credentials assume before talking to ECR. |
| `docker_quadlet_auth_file` | `/etc/containers/blcks-auth.json` | Registry auth file referenced by every unit. |
| `docker_quadlet_aws_dir` | `/etc/containers/aws` | Directory holding the helper's AWS credentials and config. |

Each entry of `docker_quadlet_containers` takes:

| Key | Required | Description |
| --- | --- | --- |
| `name` | yes | Unit and container name; `[a-zA-Z0-9][a-zA-Z0-9_-]*`. |
| `image` | yes | Fully qualified image reference. |
| `ports` | no | List of `PublishPort` values, e.g. `"8080:80"`. |
| `environment` | no | Mapping of environment variables. |
| `volumes` | no | List of `Volume` values, e.g. `"/srv/data:/data"`. |
| `command` | no | Arguments replacing the image's default command. |
| `network` | no | Raw `Network` value for the container; overrides `docker_quadlet_network`. |
| `podman_args` | no | List of raw podman arguments. |
| `restart` | no | Overrides `docker_quadlet_restart` for this container. |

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
