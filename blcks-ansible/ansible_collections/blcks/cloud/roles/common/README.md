# `common` role

Base configuration applied to every blcks-managed Debian host. It updates the
apt cache, upgrades all installed packages and (by default) removes packages that
are no longer required.

The role only supports Debian-family systems and fails fast on anything else.

## Role variables

| Variable | Default | Description |
| --- | --- | --- |
| `common_apt_upgrade` | `dist` | apt upgrade strategy (`safe`, `full`, `dist`, `yes`). |
| `common_apt_autoremove` | `true` | Autoremove/autoclean unused packages after upgrading. |

## Example playbook

```yaml
- hosts: all
  roles:
    - role: cloud.blcks.common
```
