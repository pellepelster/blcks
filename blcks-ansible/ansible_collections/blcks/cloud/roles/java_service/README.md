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

See `meta/argument_specs.yml` for all variables.
