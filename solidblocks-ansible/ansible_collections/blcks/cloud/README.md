# solidblocks-ansible

The `cloud.blcks` Ansible collection for configuring blcks-managed hosts.

## Roles

- [`common`](roles/common/README.md) — base setup for Debian hosts; keeps the
  system up to date.

## Usage

Build and install the collection from this directory:

```sh
ansible-galaxy collection build
ansible-galaxy collection install cloud-blcks-*.tar.gz
```

Then reference its roles by their fully-qualified name:

```yaml
- hosts: all
  roles:
    - role: cloud.blcks.common
```
