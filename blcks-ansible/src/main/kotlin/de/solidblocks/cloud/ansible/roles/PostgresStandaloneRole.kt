package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import de.solidblocks.pki.CertificateWithKey
import java.time.LocalTime
import kotlin.math.ceil
import kotlin.math.min
import kotlin.time.DurationUnit

data class PgbackrestRetention(
    val recoveryWindowDays: Int = DEFAULT_RECOVERY_WINDOW_DAYS,
) {
    init {
        require(recoveryWindowDays in MIN_RECOVERY_WINDOW_DAYS..MAX_RECOVERY_WINDOW_DAYS) {
            "recoveryWindowDays must be $MIN_RECOVERY_WINDOW_DAYS..$MAX_RECOVERY_WINDOW_DAYS, was $recoveryWindowDays"
        }
    }

    fun fullCount(fullSchedule: Schedule): Int = ceil(recoveryWindowDays / fullSchedule.interval.toDouble(DurationUnit.DAYS)).toInt() + 1

    fun archiveCount(fullSchedule: Schedule): Int = fullCount(fullSchedule)

    fun diffCount(): Int = min(recoveryWindowDays + 1, MAX_DIFF_COUNT)

    companion object {
        const val DEFAULT_RECOVERY_WINDOW_DAYS = 7

        const val MIN_RECOVERY_WINDOW_DAYS = 7

        const val MAX_RECOVERY_WINDOW_DAYS = 30

        const val MAX_DIFF_COUNT = 14
    }
}

data class PgbackrestS3Config(
    val bucket: String,
    val key: String,
    val keySecret: String,
    val cipherPass: String,
    val region: String = "eu-central-1",
    val endpoint: String = "s3.$region.amazonaws.com",
    val uriStyle: String = "host",
    val repoPath: String? = null,
    val retention: PgbackrestRetention = PgbackrestRetention(),
    val fullSchedule: Schedule = Schedule.Daily(LocalTime.of(2, 0)),
    val diffSchedule: Schedule? = null,
    val incrSchedule: Schedule = Schedule.Hourly(minute = 30),
)

data class PostgresStandaloneRole(
    val id: String,
    val baseDataDir: String,
    val password: String,
    val dataMount: String? = null,
    val port: Int = 5432,
    val version: Int = 18,
    val trackIoTiming: Boolean = true,
    val exporterPort: Int? = null,
    val pgbackrest: PgbackrestS3Config? = null,
    val serverCertificate: CertificateWithKey? = null,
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

    val metricsUrl: String? get() = exporterPort?.let { "http://localhost:$it/metrics" }

    val dataDir: String get() = "$baseDataDir/$id/$version"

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
                put("postgres_standalone_pgbackrest_retention_full", "${it.retention.fullCount(it.fullSchedule)}")
                put("postgres_standalone_pgbackrest_retention_archive", "${it.retention.archiveCount(it.fullSchedule)}")
                put("postgres_standalone_pgbackrest_retention_diff", "${it.retention.diffCount()}")
                put("postgres_standalone_pgbackrest_full_on_calendar", it.fullSchedule.onCalendar())
                put("postgres_standalone_pgbackrest_diff_enabled", "${it.diffSchedule != null}")
                it.diffSchedule?.let { schedule -> put("postgres_standalone_pgbackrest_diff_on_calendar", schedule.onCalendar()) }
                put("postgres_standalone_pgbackrest_incr_on_calendar", it.incrSchedule.onCalendar())
            }
        }

    override val removalVars: Map<String, String> = vars + ("postgres_standalone_undeploy" to "true")

    companion object {
        const val DEFAULT_EXPORTER_PORT = 9187

        private const val MAX_PORT = 65535
    }
}
