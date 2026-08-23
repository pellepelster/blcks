# `common` role

Base configuration applied to every blcks-managed Debian host. It updates the
apt cache, upgrades all installed packages and (by default) removes packages that
are no longer required.

The role only supports Debian-family systems and fails fast on anything else.

See `meta/argument_specs.yml` for all variables.

## Example playbook

```yaml
- hosts: all
  roles:
    - role: blcks.cloud.common
```
