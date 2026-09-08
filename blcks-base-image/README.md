# blcks-base-image

The base image every container image blcks builds itself is based on. Built with
`mise dev:base:build`, which `mise dev:controller:build` runs first.

It exists to keep the unprivileged account in one place. Every container in a
deployed environment runs as uid and gid **10000**, and every directory bind
mounted into one is owned by the same numbers - see the
[docker_quadlet](../blcks-ansible/ansible_collections/blcks/cloud/roles/docker_quadlet/README.md)
role, which is what puts the containers on that account, and
[STORAGE.md](../doc/architecture/STORAGE.md) for who owns what on the host.

The account is a real passwd entry (`blcks`), so a process that looks its own user
up finds one, with `nologin` and no password: nothing is meant to log in as it.

The image also carries the JRE, copied from the vendor image rather than installed
from Debian, so the controller keeps running on the exact build it is tested
against. Only the runtime is taken; the vendor entrypoint that syncs the operating
system trust store into the JVM one is not, and the JRE's own `cacerts` is what
verifies a peer.

Images from a vendor - keycloak, caddy, vector, VictoriaLogs, vmauth - are **not**
rebuilt on this base. A quadlet unit runs them as the same account through `User=`,
which needs no account inside the image, and rebuilding them would put this project
between an upstream patch release and the environments that need it.
