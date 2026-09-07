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

`java_service_structured_logging` writes
`logging.structured.format.console=ecs` into
`/opt/<id>/config/application.properties`, which turns the application's console
log into ECS json. That directory is where spring boot looks relative to its
working directory, which the unit sets to `/opt/<id>` - so the same file serves a
jar and a zip start script, and the unit itself knows nothing about it. The file
is written whatever the switch is set to, so turning it off takes the property
away again instead of leaving it behind.

`java_service_metrics` says what the application exports for a scraper to read.
Empty exports nothing. `jmx_exporter` attaches the Prometheus JMX exporter to the
application as a javaagent, which answers the readings of the java virtual
machine itself - heap, garbage collection, threads and classes - as prometheus
text on `127.0.0.1:<java_service_metrics_port>`.

Debian packages no JMX exporter, so the role downloads the jar from the release
of the project and refuses a file whose digest is not
`java_service_jmx_exporter_checksum`. The agent is attached through
`JAVA_TOOL_OPTIONS` in `/opt/<id>/config/environment`, not through `ExecStart`: a
zip starts through the script of the application, which this role does not write,
and `JAVA_TOOL_OPTIONS` reaches the jar and that script alike. Thus the
environment must not set `JAVA_TOOL_OPTIONS` itself, and the role refuses a run
that does. The jvm writes one `Picked up JAVA_TOOL_OPTIONS:` line to its error
output when it starts.

The configuration in `/opt/<id>/config/jmx-exporter.yaml` gives an empty list of
rules. The agent then answers the readings of the java virtual machine only. A
configuration with no rules at all is not the same thing: the agent would read
every MBean of the application beside them, which is much more data for readings
no chart shows.

The exporter listens on the loopback, because the only reader is the shipper on
the same machine. Give `http://localhost:<port>/metrics` to
`vector_service_scrape_endpoints` for the readings to reach the metrics store.
An empty `java_service_metrics` removes the agent and its configuration again,
the same rule the properties file follows.

`java_service_domain` puts caddy in front of the application: caddy is installed,
gets one site file of its own below `java_service_caddy_sites_dir`
(`/etc/caddy/conf.d/<id>.caddy`) and forwards the domain to
`127.0.0.1:<java_service_port>`. The application keeps its own port and is not
moved: caddy adds the name and the certificate, and nothing else. With
`java_service_ssl` (the default) caddy gets a certificate for the domain from
Let's Encrypt, issued to `java_service_acme_email`, and redirects http to https;
with it off caddy answers on port 80 only, for an environment whose names are not
public. The domain must already resolve to the machine, because the certificate
is issued against an http request to that name.

`java_service_caddy_config` (`/etc/caddy/Caddyfile`) holds no site of its own. It
sets the global options and imports each site file, so a machine that runs two
java services has two site files instead of one file that two roles write over
each other. An empty `java_service_domain` takes the site of this service away
again and reloads caddy, the same rule the properties file follows.

Key behaviours:

- The application is root-owned and group-readable: the service user runs it
  but cannot replace it. For a zip the role sets these permissions itself
  (`u=rwX,g=rX,o=`) and does not keep the permissions from the archive, so an
  archive cannot make the tree writable for the account that runs it. The role
  sets the start script to `0750`. `java_service_zip_bin` must be a path of
  `[A-Za-z0-9._-]` names below the zip root: the role refuses a leading slash and
  a `..`, which name a file outside `/opt/<id>` in `ExecStart`.
- The unit sets `UMask=0027`, so other accounts on the machine cannot read the
  files that the application writes while it runs.
- The unit sets `SuccessExitStatus=143`. A jvm that is asked to stop runs its
  shutdown hooks and then exits with 128+15, so without it a stopped service
  would read as `failed (Result: exit-code)`.
- A changed jar, zip, unit, properties file, environment file or JMX exporter
  restarts the running service; an unchanged re-run changes nothing.
- Both paths are controller-local: the files are uploaded from the machine
  running ansible.
- A changed site file reloads caddy rather than restarting it, so the
  certificates it already holds are kept.
- The id names everything a machine keys off - the unit file, the account the
  service runs as, the `/opt` directory - so it has to be short (a linux account
  name is capped at 32 characters) and unique. `java_service_name` is what a
  human reads instead: the unit's description and the comment on the account,
  so `systemctl status` and `getent passwd` say which service an id belongs to.

## Undeploy

Set `java_service_undeploy: true` to tell the role the service must be absent.
The role then installs and converges nothing. It:

- Removes the caddy site of the service and reloads caddy, whatever
  `java_service_domain` holds. The name stops answering before the application
  it forwards to goes down.
- Stops `<java_service_id>.service` and disables it. A stop alone would leave
  the unit wanted by `multi-user.target`, and the next boot would start the
  service again.

Only this service is touched. Each task names this service's own unit and its
own site file, and nothing the host shares - the JRE, caddy, the caddy
configuration - is removed, so the other services on the machine keep running.

What stays: the application below `/opt/<id>`, its configuration, the account
the service runs as and the unit file. A run with `java_service_undeploy` back
to `false` converges and starts the service again from what is still there.

Neither `java_service_jar_file` nor `java_service_zip` is read on this path, and
the usual rule that exactly one of them must be set is not asserted: a caller
reconciling toward absent no longer holds the artifact.

See `meta/argument_specs.yml` for all variables.
