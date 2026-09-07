package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import de.solidblocks.pki.CertificateWithKey
import java.time.LocalTime

data class PgbackrestS3Config(
    val bucket: String,
    val key: String,
    val keySecret: String,
    // The passphrase belongs to the repository, not the host: restoring on a
    // replacement host needs the same one. A rotated passphrase gets a
    // repository of its own below [repoPath] - pgBackRest neither reads nor
    // re-encrypts a repository written under the passphrase before it - so the
    // instance keeps backing up, and only the retired passphrase reads what was
    // written under it.
    val cipherPass: String,
    val region: String = "eu-central-1",
    // AWS rejects the global s3.amazonaws.com endpoint for buckets outside
    // us-east-1 with a 307 redirect, so default to the region's endpoint.
    val endpoint: String = "s3.$region.amazonaws.com",
    val uriStyle: String = "host",
    // Left unset the role derives /pgbackrest/<instance id>/<version>, which
    // keeps instances sharing a bucket from writing into the same repository.
    // The role appends a digest of [cipherPass] below whatever it is given, so
    // the repositories of two passphrases of one instance never collide.
    val repoPath: String? = null,
    val retentionFull: Int = 2,
    /** When the full backup runs. The early morning keeps it away from the busy hours. */
    val fullSchedule: Schedule = Schedule.Daily(LocalTime.of(2, 0)),
    /**
     * When the incremental backup runs.
     *
     * Offset from the full backup, because the two share the lock of the repository: an
     * incremental backup that starts while the full one still holds it fails.
     */
    val incrSchedule: Schedule = Schedule.Hourly(minute = 30),
)

data class PostgresStandaloneRole(
    val id: String,
    val baseDataDir: String,
    val password: String,
    val port: Int = 5432,
    val version: Int = 18,
    /** Whether the instance times its block reads and writes, which is what makes I/O latency readable. */
    val trackIoTiming: Boolean = true,
    /**
     * Port the Prometheus exporter answers the instance's metrics on, or null to run none.
     *
     * The role builds the exporter's connection string from the superuser and the port above, so
     * nothing here restates the instance's credential. The exporter listens on the loopback and
     * sends nothing anywhere; whoever ships metrics from this machine scrapes [metricsUrl].
     *
     * At most one instance per host may run one - the Debian package ships a single unit and a
     * single environment file - and the role fails a play in which two instances ask for it.
     */
    val exporterPort: Int? = null,
    val pgbackrest: PgbackrestS3Config? = null,
    // When set, TLS is enabled and remote connections must use it.
    val serverCertificate: CertificateWithKey? = null,
    // PEM CA certificate; when set, remote connections must present a client
    // certificate signed by this CA.
    val clientCaCertificate: String? = null,
) : TypedRole {
    init {
        require(clientCaCertificate == null || serverCertificate != null) {
            "clientCaCertificate requires a serverCertificate, TLS cannot be enabled without one"
        }
        require(exporterPort == null || exporterPort in 1..MAX_PORT) { "exporterPort must be a port, got $exporterPort" }
    }

    /**
     * Where the instance's metrics are read from, for whoever scrapes them, or null when no
     * exporter runs. On the loopback: the exporter answers there and nowhere else.
     */
    val metricsUrl: String? get() = exporterPort?.let { "http://localhost:$it/metrics" }

    /**
     * The cluster's data directory. The role appends `<instance id>/<version>` to the base
     * directory itself - a cluster restores only into its own major version, and two instances
     * must not share a directory - and this says the same thing on this side, for the paths a
     * caller has to know about.
     */
    val dataDir: String get() = "$baseDataDir/$id/$version"

    /**
     * Where the server writes its log, one json document per record.
     *
     * Beside the cluster's data directory rather than below it: initdb creates that directory as
     * 0700, so nothing but the postgres user could enter it, and a log shipper does not run as
     * postgres. It stays on the storage the data lives on all the same, so a log outlives the
     * machine the way the data does.
     *
     * Whoever ships this log is given this path rather than building one of its own.
     */
    val logDir: String get() = "$baseDataDir/$id/logs"

    override val name = "blcks.cloud.postgres_standalone"
    override val vars: Map<String, String> =
        buildMap {
            put("postgres_standalone_version", "$version")
            put("postgres_standalone_instance_id", id)
            put("postgres_standalone_base_data_dir", baseDataDir)
            put("postgres_standalone_log_dir", logDir)
            put("postgres_standalone_track_io_timing", trackIoTiming.toString())
            put("postgres_standalone_port", "$port")
            put("postgres_standalone_superuser_password", password)
            exporterPort?.let {
                put("postgres_standalone_exporter_enabled", "true")
                put("postgres_standalone_exporter_port", "$it")
            }
            serverCertificate?.let {
                put("postgres_standalone_server_certificate", it.certificatePem)
                put("postgres_standalone_server_certificate_key", it.privateKeyPem)
            }
            clientCaCertificate?.let {
                put("postgres_standalone_client_ca_certificate", it)
            }
            pgbackrest?.let {
                put("postgres_standalone_pgbackrest_enabled", "true")
                put("postgres_standalone_pgbackrest_s3_bucket", it.bucket)
                put("postgres_standalone_pgbackrest_s3_key", it.key)
                put("postgres_standalone_pgbackrest_s3_key_secret", it.keySecret)
                put("postgres_standalone_pgbackrest_cipher_pass", it.cipherPass)
                put("postgres_standalone_pgbackrest_s3_region", it.region)
                put("postgres_standalone_pgbackrest_s3_endpoint", it.endpoint)
                put("postgres_standalone_pgbackrest_s3_uri_style", it.uriStyle)
                it.repoPath?.let { repoPath ->
                    put("postgres_standalone_pgbackrest_repo_path", repoPath)
                }
                put("postgres_standalone_pgbackrest_retention_full", "${it.retentionFull}")
                put("postgres_standalone_pgbackrest_full_on_calendar", it.fullSchedule.onCalendar())
                put("postgres_standalone_pgbackrest_incr_on_calendar", it.incrSchedule.onCalendar())
            }
        }

    /**
     * The same role told the instance must be absent: it stops and disables the instance and takes
     * a final backup, and keeps the data directory and the repository - see the role's
     * `undeploy.yml`. A removal is not a drop.
     */
    override val removalVars: Map<String, String> = vars + ("postgres_standalone_undeploy" to "true")

    companion object {
        /** What the exporter's own package listens on. */
        const val DEFAULT_EXPORTER_PORT = 9187

        private const val MAX_PORT = 65535
    }
}
