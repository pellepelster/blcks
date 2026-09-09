package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import de.solidblocks.pki.CertificateWithKey
import java.time.LocalTime

data class PgbackrestS3Config(
    val bucket: String,
    val key: String,
    val keySecret: String,
    // The passphrase belongs to the repository, not the server: a replacement server needs the
    // same one. A rotated passphrase gets a repository of its own below [repoPath], because
    // pgBackRest cannot read one written under another passphrase.
    val cipherPass: String,
    val region: String = "eu-central-1",
    // AWS rejects the global s3.amazonaws.com endpoint for buckets outside
    // us-east-1 with a 307 redirect, so default to the region's endpoint.
    val endpoint: String = "s3.$region.amazonaws.com",
    val uriStyle: String = "host",
    // Left unset, the role derives /pgbackrest/<instance id>/<version>, so instances sharing a
    // bucket cannot write into one repository. The role appends a digest of [cipherPass] below
    // whatever it is given.
    val repoPath: String? = null,
    val retentionFull: Int = 2,
    /** When the full backup runs. The early morning keeps it away from the busy hours. */
    val fullSchedule: Schedule = Schedule.Daily(LocalTime.of(2, 0)),
    /**
     * When the incremental backup runs. Offset from the full backup, because the two share the
     * repository lock.
     */
    val incrSchedule: Schedule = Schedule.Hourly(minute = 30),
)

data class PostgresStandaloneRole(
    val id: String,
    val baseDataDir: String,
    val password: String,
    /**
     * The mount point [baseDataDir] lies on, or null when the role is not to check one.
     *
     * When set, the role refuses to run while nothing is mounted there. An undeploy would
     * otherwise read an unmounted root as an instance that has no data and skip the final backup,
     * and a deploy would initialise the cluster on the root disk, which dies with the machine.
     */
    val dataMount: String? = null,
    val port: Int = 5432,
    val version: Int = 18,
    /** Whether the instance times its block reads and writes, which is what makes I/O latency readable. */
    val trackIoTiming: Boolean = true,
    /**
     * Port the Prometheus exporter answers the instance's metrics on, or null to run none.
     *
     * The role builds the exporter's connection string from the superuser and the port above, so
     * nothing here restates the secret. The exporter listens on the loopback only; a shipper
     * scrapes [metricsUrl].
     *
     * At most one instance per server may run one, because the Debian package ships a single unit,
     * and the role fails a play in which two instances ask for it.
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
        require(dataMount == null || (dataMount.startsWith("/") && baseDataDir.startsWith("$dataMount/"))) {
            "dataMount must be an absolute path that baseDataDir lies below, got '$dataMount' for '$baseDataDir'"
        }
        require(clientCaCertificate == null || serverCertificate != null) {
            "clientCaCertificate requires a serverCertificate, TLS cannot be enabled without one"
        }
        require(exporterPort == null || exporterPort in 1..MAX_PORT) { "exporterPort must be a port, got $exporterPort" }
    }

    /** Where a scraper reads the instance's metrics, or null when no exporter runs. Loopback only. */
    val metricsUrl: String? get() = exporterPort?.let { "http://localhost:$it/metrics" }

    /**
     * The cluster's data directory. The role appends `<instance id>/<version>` to the base
     * directory itself, because a cluster restores only into its own major version and two
     * instances must not share a directory. Restated here for callers that need the path.
     */
    val dataDir: String get() = "$baseDataDir/$id/$version"

    /**
     * Where the cluster writes its log, one json document per record.
     *
     * Beside the data directory rather than below it, because initdb creates that as 0700 and a
     * log shipper does not run as postgres. Still on the storage the data lives on, so the log
     * outlives the server. A shipper is handed this path rather than building one.
     */
    val logDir: String get() = "$baseDataDir/$id/logs"

    override val name = "blcks.cloud.postgres_standalone"
    override val vars: Map<String, String> =
        buildMap {
            put("postgres_standalone_version", "$version")
            put("postgres_standalone_instance_id", id)
            put("postgres_standalone_base_data_dir", baseDataDir)
            dataMount?.let { put("postgres_standalone_data_mount", it) }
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
     * The same role told the instance must be absent: it stops and disables the instance, takes a
     * final backup, and keeps the data directory and the repository - see the role's
     * `undeploy.yml`. A removal is not a drop.
     */
    override val removalVars: Map<String, String> = vars + ("postgres_standalone_undeploy" to "true")

    companion object {
        /** What the exporter's own package listens on. */
        const val DEFAULT_EXPORTER_PORT = 9187

        private const val MAX_PORT = 65535
    }
}
