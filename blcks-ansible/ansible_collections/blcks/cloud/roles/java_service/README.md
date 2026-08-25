# `java_service` role

Runs a java application as a systemd service: installs a JRE
(`openjdk-<java_service_java_version>-jre-headless`), creates a system user and
group named `java_service_id`, deploys the application below
`/opt/<java_service_id>` and starts it as that user via a systemd unit of the
same name.

Two application formats, exactly one of which must be configured:

- `java_service_jar_file` - a standalone (fat) jar, deployed to
  `/opt/<id>/service.jar` and started with `java -jar`.
- `java_service_zip` - an application archive (e.g. a Gradle `distZip`)
  extracted below `/opt/<id>` and started via its start script, named by
  `java_service_zip_bin` relative to the zip root
  (e.g. `dist/bin/my-service`).

Key behaviours:

- The application is root-owned and group-readable: the service user runs it
  but cannot replace it.
- A changed jar, zip or unit restarts the running service; an unchanged re-run
  changes nothing.
- Both paths are controller-local: the files are uploaded from the machine
  running ansible.
- The id names everything a machine keys off - the unit file, the account the
  service runs as, the `/opt` directory - so it has to be short (a linux account
  name is capped at 32 characters) and unique. `java_service_name` is what a
  human reads instead: the unit's description and the comment on the account,
  so `systemctl status` and `getent passwd` say which service an id belongs to.

See `meta/argument_specs.yml` for all variables.
