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
- Each run makes the directory the same as the source. The role installs the new
  and the changed files. It also deletes the files and the directories that the
  source does not contain, so a file deleted from the source stops being served
  after the next run of the playbook.
- Keep nothing but the static files in the directory. The role deletes all other
  content, because it compares the full directory tree with the source.
- The source is read on the control node, the installed files on the controller.
  The role compares the two by the path of each entry relative to its own root.

See `meta/argument_specs.yml` for all variables.
