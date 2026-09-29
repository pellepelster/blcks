# `common` role

Base configuration applied to every blcks-managed Debian host. It updates the
apt cache, upgrades all installed packages and (by default) removes packages that
are no longer required.

The upgrade above only happens while the playbook runs. To keep the host up to
date between two runs, the role also installs `unattended-upgrades` and gives it a
schedule. `unattended-upgrades` runs from `apt-daily-upgrade.service`, which the
`apt` package ships together with the timer that starts it, so the role writes no
unit of its own: it drops
`/etc/systemd/system/apt-daily-upgrade.timer.d/blcks-schedule.conf` on the vendor
timer and turns the periodic apt work on in
`/etc/apt/apt.conf.d/20auto-upgrades`.

Each run is delayed by a random part of the following hour
(`common_unattended_upgrades_randomized_delay`), so that the hosts do not all
reach the mirrors in the same second. The schedule gives the start of that window,
not the moment of the run.

The host never restarts itself for an update. An update that needs a restart waits
for the next run of the playbook.

With `common_needrestart_enabled` (the default) the role installs `needrestart` and
sets it to list only (`/etc/needrestart/conf.d/blcks.conf`). Its apt hook would
otherwise restart the services an upgrade touched, unattended upgrades included.
The controller runs `needrestart -b` over ssh to learn whether the running kernel
is the one installed, which is how a pending restart becomes visible.

The role only supports Debian-family systems and fails fast on anything else.

See `meta/argument_specs.yml` for all variables.

## Example playbook

```yaml
- hosts: all
  roles:
    - role: blcks.cloud.common
      common_unattended_upgrades_on_calendar: "Sun *-*-* 03:00:00 UTC"
```

## Reporting the SBOM

With `common_syft_enabled`, the role installs [Syft][syft] and makes the host
report what it has installed. Debian ships no syft package, so the binary comes
from the release of the project and `get_url` refuses an archive whose digest is
not the one pinned in `common_syft_checksums`.

`/usr/local/bin/blcks-syft-report` scans the host once, writes the SBOM in both
formats out of that one scan, and posts each document to its endpoint:

| pass       | goes to                                     |
|------------|---------------------------------------------|
| CycloneDX  | `common_syft_cyclonedx_report_endpoint_url` |
| SPDX       | `common_syft_spdx_report_endpoint_url`      |

Scanning once rather than once per format halves the work, and makes the two
documents say the same moment - which is what dates the report on the controller.

The scan reads `common_syft_scan_target`, the whole disk by default. The package
database alone names the packages, but the distribution that a package URL is
built from is in `/etc/os-release` and the license of a package is in
`/usr/share/doc`, so a scan of `/var/lib/dpkg` reports names and versions and
nothing else. The pseudo filesystems and the file catalogers are left out, which
keeps the scan at seconds and the document at what the packages need.

Kernel modules are also left out. Most in-tree modules have no version, and syft
then writes `UNKNOWN` as the version. The dpkg package of the kernel already
names the kernel that the modules come from.

Each POST carries `Authorization: Server <common_syft_api_token>`, the api token
of the server in the form `<resourceId>:<secret>`. The controller finds the server
from the resource id and compares the secret, so the report body does not have to
identify the host. The token is kept in
`/etc/blcks/syft-report.env` (mode 0600) and reaches curl through a configuration
file rather than the command line, where any user of the host could read it.

The report follows the update instead of a schedule of its own, through a drop-in
on `apt-daily-upgrade.service`:

```ini
# /etc/systemd/system/apt-daily-upgrade.service.d/blcks-syft-report.conf
[Unit]
OnSuccess=blcks-syft-report.service
```

`OnSuccess` starts the report when the upgrade exited 0. After a failed upgrade the
host reports nothing, because nothing is known to have changed. The report unit is
never enabled: only a finished upgrade starts it. Run it by hand with
`systemctl start blcks-syft-report.service`.

The same drop-in mechanism starts any other unit after an upgrade.

[syft]: https://github.com/anchore/syft
