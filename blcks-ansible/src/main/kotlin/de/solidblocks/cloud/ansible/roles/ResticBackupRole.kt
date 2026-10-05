package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalTime

data class ResticS3Config(
    val bucket: String,
    val key: String,
    val keySecret: String,
    val region: String = "eu-central-1",
    val endpoint: String = "s3.$region.amazonaws.com",
    val bucketLookup: String = "auto",
    val repoPath: String? = null,
) {
    init {
        require(bucketLookup in BUCKET_LOOKUPS) { "bucketLookup must be one of $BUCKET_LOOKUPS, got '$bucketLookup'" }
    }

    companion object {
        private val BUCKET_LOOKUPS = setOf("auto", "dns", "path")
    }
}

data class ResticBackupRole(
    val jobName: String,
    val paths: List<String>,
    val password: String,
    val s3: ResticS3Config,
    val exclude: List<String> = emptyList(),
    val schedule: Schedule = Schedule.Daily(LocalTime.of(3, 0)),
    val keepHourly: Int = 0,
    val keepDaily: Int = 7,
    val keepWeekly: Int = 4,
    val keepMonthly: Int = 12,
) : TypedRole {
    init {
        require(JOB_NAME.matches(jobName)) { "jobName must match ${JOB_NAME.pattern}, got '$jobName'" }
        require(paths.isNotEmpty()) { "a backup job needs at least one path" }
        require(paths.all { it.startsWith("/") && it.none { char -> char in FORBIDDEN_IN_UNIT } }) {
            "paths must be absolute and free of quotes and line breaks, got $paths"
        }
        require(exclude.all { it.isNotEmpty() && it.none { char -> char in FORBIDDEN_IN_UNIT } }) {
            "exclude patterns must be free of quotes and line breaks, got $exclude"
        }
        listOf(
            "password" to password,
            "s3 key" to s3.key,
            "s3 key secret" to s3.keySecret,
            "s3 bucket" to s3.bucket,
            "s3 region" to s3.region,
            "s3 endpoint" to s3.endpoint,
        ).forEach { (what, value) ->
            require(ENV_VALUE.matches(value)) { "the $what must be a single-line value free of quotes and backslashes" }
        }
        require(s3.repoPath == null || ENV_VALUE.matches(s3.repoPath)) {
            "the repository path must be a single-line value free of quotes and backslashes"
        }
        require(keepHourly >= 0 && keepDaily >= 0 && keepWeekly >= 0 && keepMonthly >= 0) {
            "a retention count cannot be negative"
        }
    }

    val command: String get() = "/usr/local/sbin/restic-$jobName"

    val unit: String get() = "restic-$jobName"

    val lockFile: String get() = "/run/lock/restic-$jobName.lock"

    override val name = "blcks.cloud.restic_backup"

    override val vars: Map<String, String> =
        buildMap {
            put("restic_backup_name", jobName)
            put("restic_backup_paths", json.encodeToString(paths))
            put("restic_backup_exclude", json.encodeToString(exclude))
            put("restic_backup_password", password)
            put("restic_backup_s3_bucket", s3.bucket)
            put("restic_backup_s3_key", s3.key)
            put("restic_backup_s3_key_secret", s3.keySecret)
            put("restic_backup_s3_region", s3.region)
            put("restic_backup_s3_endpoint", s3.endpoint)
            put("restic_backup_s3_bucket_lookup", s3.bucketLookup)
            s3.repoPath?.let { put("restic_backup_repo_path", it) }
            put("restic_backup_on_calendar", schedule.onCalendar())
            put("restic_backup_keep_hourly", "$keepHourly")
            put("restic_backup_keep_daily", "$keepDaily")
            put("restic_backup_keep_weekly", "$keepWeekly")
            put("restic_backup_keep_monthly", "$keepMonthly")
        }

    companion object {
        private val JOB_NAME = Regex("[a-z0-9][a-z0-9-]*")

        private val FORBIDDEN_IN_UNIT = setOf('"', '\n', '\r')

        private val ENV_VALUE = Regex("[^\\s#'\\\\][^\\n\\r'\\\\]*")

        private val json = Json
    }
}
