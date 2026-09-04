# `blcks_static` role

Installs the platform's static files on the controller: the contents of
`blcks_static_src` on the control node go into `blcks_static_dir` on the machine.

Key behaviours:

- The directory is what caddy serves at `static.<root domain>`. The controller
  builds that route from `solidblocks.static-dir` (see `CaddyProxyManager`), and
  the caddy container mounts the directory read only at the same path, so both
  sides must name the same directory.
- Only files are served: caddy answers no index document and lists no directory,
  so a request that names no file gets a 404.
- Everything is owned by `root` and world readable (`0644`, directories `0755`),
  because caddy only reads it.
- Create and update only. A file removed from the source stays on the machine and
  keeps being served; deletion is a manual operation.

See `meta/argument_specs.yml` for all variables.
