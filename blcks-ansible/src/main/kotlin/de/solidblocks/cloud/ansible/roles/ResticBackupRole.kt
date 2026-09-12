package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalTime

/**
 * The S3 repository a restic backup job writes to.
 *
 * The bucket only ever sees ciphertext: the repository is encrypted with the job's password, which
 * belongs to the repository rather than to the machine. A replacement machine needs the same one,
 * and a rotated password gets a repository of its own below [repoPath], because restic cannot read
 * a repository that was written under another password.
 */
data class ResticS3Config(
    val bucket: String,
    val key: String,
    val keySecret: String,
    val region: String = "eu-central-1",
    // AWS answers the global s3.amazonaws.com endpoint with a 307 redirect for buckets outside
    // us-east-1, so default to the endpoint of the region.
    val endpoint: String = "s3.$region.amazonaws.com",
    /**
     * How restic resolves the bucket: `dns` (virtual-hosted, AWS), `path` (most S3-compatible
     * stores) or `auto` to let restic probe.
     */
    val bucketLookup: String = "auto",
    /**
     * Left unset, the role derives `/restic/<job name>/<digest of the password>`, so jobs sharing
     * a bucket cannot write into one repository and a rotated password starts a fresh one. An
     * override loses both properties.
     */
    val repoPath: String? = null,
) {
    init {
        require(bucketLookup in BUCKET_LOOKUPS) { "bucketLookup must be one of $BUCKET_LOOKUPS, got '$bucketLookup'" }
    }

    companion object {
        private val BUCKET_LOOKUPS = setOf("auto", "dns", "path")
    }
}

/**
 * One scheduled, encrypted restic backup job: the given paths go to an S3 repository on the given
 * schedule, and the retention policy is applied after every backup that went through.
 *
 * A machine runs as many jobs as it is applied roles, one per [jobName]: the name gives the systemd
 * units (`restic-<name>.service` and `.timer`), the environment file, the command that reaches the
 * repository (`/usr/local/sbin/restic-<name>`) and the repository path. So two jobs on one machine
 * back up different directories on different schedules, and either one is restored on its own with
 * its own command:
 *
 * ```
 * sudo restic-<name> restore latest --target /
 * ```
 *
 * Two jobs with one name would share all of that, and the second would replace the first. The role
 * fails a run in which one name is applied twice to a machine.
 *
 * A backup and a restore of one job never run at the same time (see [lockFile]).
 *
 * A backup path that holds nothing - it does not exist, or it is a directory with no entries - and
 * has a snapshot in the repository is restored when the role is applied, before the timer is
 * installed. So a replacement machine comes back with its data, and no backup of an empty path is
 * taken. A path that holds anything is left as it is.
 *
 * @param paths the absolute paths the job backs up.
 * @param exclude restic exclude patterns the job leaves out.
 * @param schedule when the backup runs. Two jobs on one machine are better given moments of their
 *   own: they read the same disk and write over the same connection.
 * @param keepHourly hourly snapshots kept by `restic forget`. Zero leaves the hours out of the
 *   policy, which suits a job that runs once a day, where the daily count keeps that run anyway. A
 *   job that runs several times a day keeps its hours only by naming how many of them; without it
 *   the runs of one day are thinned to what the counts below name.
 * @param keepDaily daily snapshots kept by `restic forget`.
 * @param keepWeekly weekly snapshots kept by `restic forget`.
 * @param keepMonthly monthly snapshots kept by `restic forget`.
 */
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
        // the name is a systemd unit name, a file name and a path segment of the repository
        require(JOB_NAME.matches(jobName)) { "jobName must match ${JOB_NAME.pattern}, got '$jobName'" }
        require(paths.isNotEmpty()) { "a backup job needs at least one path" }
        // absolute, and free of the double quotes the unit wraps every path in
        require(paths.all { it.startsWith("/") && it.none { char -> char in FORBIDDEN_IN_UNIT } }) {
            "paths must be absolute and free of quotes and line breaks, got $paths"
        }
        require(exclude.all { it.isNotEmpty() && it.none { char -> char in FORBIDDEN_IN_UNIT } }) {
            "exclude patterns must be free of quotes and line breaks, got $exclude"
        }
        // these reach the machine as an environment file the shell reads back, one line per value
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

    /** The command that reaches this job's repository, and nothing else. What restores this job. */
    val command: String get() = "/usr/local/sbin/restic-$jobName"

    /** The units the job runs as. `<unit>.service` takes the backup, `<unit>.timer` starts it. */
    val unit: String get() = "restic-$jobName"

    /**
     * What keeps a backup and a restore of this job apart. A backup taken while a restore runs
     * would snapshot a directory that is half restored, and restic does not prevent it: both take
     * a shared repository lock, and only prune takes an exclusive one. Jobs hold their own lock, so
     * they still run at the same time.
     */
    val lockFile: String get() = "/run/lock/restic-$jobName.lock"

    override val name = "blcks.cloud.restic_backup"

    override val vars: Map<String, String> =
        buildMap {
            put("restic_backup_name", jobName)
            // Role variables are strings, so the lists cross over as JSON and the role decodes
            // them; a plain playbook passes the same structures as lists.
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

        /**
         * What a value written to the job's environment file must look like, so both systemd and
         * the shell read it back as it was written: single-line, not starting with whitespace or
         * `#`, free of `'` and `\`. The role asserts the same on the machine.
         */
        private val ENV_VALUE = Regex("[^\\s#'\\\\][^\\n\\r'\\\\]*")

        private val json = Json
    }
}
