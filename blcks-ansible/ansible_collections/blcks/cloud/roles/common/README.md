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

The role only supports Debian-family systems and fails fast on anything else.

See `meta/argument_specs.yml` for all variables.

## Example playbook

```yaml
- hosts: all
  roles:
    - role: blcks.cloud.common
      common_unattended_upgrades_on_calendar: "Sun *-*-* 03:00:00 UTC"
```

## Running another unit after an upgrade

`apt-daily-upgrade.service` is a normal unit, so a drop-in on it starts a unit of
yours when the upgrade is done:

```ini
# /etc/systemd/system/apt-daily-upgrade.service.d/after.conf
[Unit]
OnSuccess=your-unit.service
```

The unit starts after each run that exits 0, and not only after a run that
installed something.
