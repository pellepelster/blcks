package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.maps.shouldNotContainKey
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.time.LocalTime

class ResticBackupRoleTest {
    private fun s3() = ResticS3Config(bucket = "bucket", key = "key", keySecret = "secret")

    @Test
    fun `renders the paths and the repository as role variables`() {
        val role =
            ResticBackupRole(
                jobName = "documents",
                paths = listOf("/srv/documents", "/srv/more"),
                password = "repository-secret",
                s3 = s3(),
                exclude = listOf("*.tmp"),
            )

        role.name shouldBe "blcks.cloud.restic_backup"
        role.vars shouldContain ("restic_backup_name" to "documents")
        // lists cross over as JSON, because a role variable is a string
        role.vars shouldContain ("restic_backup_paths" to """["/srv/documents","/srv/more"]""")
        role.vars shouldContain ("restic_backup_exclude" to """["*.tmp"]""")
        role.vars shouldContain ("restic_backup_s3_bucket" to "bucket")
        role.vars shouldContain ("restic_backup_s3_endpoint" to "s3.eu-central-1.amazonaws.com")
        role.vars shouldContain ("restic_backup_s3_bucket_lookup" to "auto")
    }

    /** Left unset, the role derives the path, which is what keeps a rotated password in a repository of its own. */
    @Test
    fun `states no repository path unless it is given one`() {
        val job = ResticBackupRole(jobName = "documents", paths = listOf("/srv/documents"), password = "pw", s3 = s3())

        job.vars shouldNotContainKey "restic_backup_repo_path"
        job.copy(s3 = s3().copy(repoPath = "/archive/documents")).vars shouldContain
            ("restic_backup_repo_path" to "/archive/documents")
    }

    @Test
    fun `backs up daily in the early morning`() {
        val role = ResticBackupRole(jobName = "documents", paths = listOf("/srv/documents"), password = "pw", s3 = s3())

        role.vars shouldContain ("restic_backup_on_calendar" to "*-*-* 03:00:00 UTC")
        // no hourly count for a job that runs once a day: the daily one keeps that run
        role.vars shouldContain ("restic_backup_keep_hourly" to "0")
        role.vars shouldContain ("restic_backup_keep_daily" to "7")
        role.vars shouldContain ("restic_backup_keep_weekly" to "4")
        role.vars shouldContain ("restic_backup_keep_monthly" to "12")
    }

    @Test
    fun `takes another schedule and another retention`() {
        val role =
            ResticBackupRole(
                jobName = "pictures",
                paths = listOf("/srv/pictures"),
                password = "pw",
                s3 = s3(),
                schedule = Schedule.Hourly(minute = 20),
                // a job that runs every hour keeps its hours, or a day of them is one snapshot
                keepHourly = 24,
                keepDaily = 2,
                keepWeekly = 1,
                keepMonthly = 0,
            )

        role.vars shouldContain ("restic_backup_on_calendar" to "*-*-* *:20:00 UTC")
        role.vars shouldContain ("restic_backup_keep_hourly" to "24")
        role.vars shouldContain ("restic_backup_keep_daily" to "2")
        role.vars shouldContain ("restic_backup_keep_weekly" to "1")
        role.vars shouldContain ("restic_backup_keep_monthly" to "0")
    }

    /**
     * Two jobs on one machine share nothing but the host: the name gives the units, the command and
     * the repository path, so either one is backed up and restored without the other.
     */
    @Test
    fun `two jobs on one machine name different units and commands`() {
        val documents = ResticBackupRole(jobName = "documents", paths = listOf("/srv/documents"), password = "pw", s3 = s3())
        val pictures =
            ResticBackupRole(
                jobName = "pictures",
                paths = listOf("/srv/pictures"),
                password = "pw",
                s3 = s3(),
                schedule = Schedule.Daily(LocalTime.of(4, 0)),
            )

        documents.unit shouldBe "restic-documents"
        pictures.unit shouldBe "restic-pictures"
        documents.command shouldBe "/usr/local/sbin/restic-documents"
        pictures.command shouldBe "/usr/local/sbin/restic-pictures"
        documents.vars["restic_backup_name"] shouldNotBe pictures.vars["restic_backup_name"]
        documents.vars["restic_backup_on_calendar"] shouldNotBe pictures.vars["restic_backup_on_calendar"]
    }

    /** Both jobs are applied in one run, so the marker of the role covers both occurrences. */
    @Test
    fun `a second job on the machine fingerprints differently`() {
        val documents = ResticBackupRole(jobName = "documents", paths = listOf("/srv/documents"), password = "pw", s3 = s3())
        val pictures = documents.copy(jobName = "pictures", paths = listOf("/srv/pictures"))

        RoleMarkers.of(listOf(documents)) shouldNotBe RoleMarkers.of(listOf(documents, pictures))
        RoleMarkers.of(listOf(documents, pictures)) shouldBe RoleMarkers.of(listOf(documents, pictures))
    }

    @Test
    fun `refuses a name that is not a unit name, a file name and a path segment`() {
        shouldThrow<IllegalArgumentException> {
            ResticBackupRole(jobName = "Documents", paths = listOf("/srv/documents"), password = "pw", s3 = s3())
        }
        shouldThrow<IllegalArgumentException> {
            ResticBackupRole(jobName = "-documents", paths = listOf("/srv/documents"), password = "pw", s3 = s3())
        }
        shouldThrow<IllegalArgumentException> {
            ResticBackupRole(jobName = "documents/pictures", paths = listOf("/srv/documents"), password = "pw", s3 = s3())
        }
    }

    @Test
    fun `refuses paths a backup unit cannot carry`() {
        shouldThrow<IllegalArgumentException> {
            ResticBackupRole(jobName = "documents", paths = emptyList(), password = "pw", s3 = s3())
        }
        shouldThrow<IllegalArgumentException> {
            ResticBackupRole(jobName = "documents", paths = listOf("srv/documents"), password = "pw", s3 = s3())
        }
        shouldThrow<IllegalArgumentException> {
            ResticBackupRole(jobName = "documents", paths = listOf("""/srv/"documents""""), password = "pw", s3 = s3())
        }
    }

    /** What the environment file cannot carry back to a restore is refused before the run. */
    @Test
    fun `refuses a secret the environment file cannot hold`() {
        shouldThrow<IllegalArgumentException> {
            ResticBackupRole(jobName = "documents", paths = listOf("/srv/documents"), password = "pass'word", s3 = s3())
        }
        shouldThrow<IllegalArgumentException> {
            ResticBackupRole(jobName = "documents", paths = listOf("/srv/documents"), password = "pw", s3 = s3().copy(key = " key"))
        }
        shouldThrow<IllegalArgumentException> {
            ResticBackupRole(
                jobName = "documents",
                paths = listOf("/srv/documents"),
                password = "pw",
                s3 = s3().copy(keySecret = "secret\nmore"),
            )
        }
    }

    /** A count below zero is not a policy restic can apply, and the role would render it verbatim. */
    @Test
    fun `refuses a retention count below zero`() {
        shouldThrow<IllegalArgumentException> {
            ResticBackupRole(
                jobName = "documents",
                paths = listOf("/srv/documents"),
                password = "pw",
                s3 = s3(),
                keepHourly = -1,
            )
        }
    }

    @Test
    fun `refuses a bucket lookup restic does not know`() {
        shouldThrow<IllegalArgumentException> { s3().copy(bucketLookup = "virtual") }
    }
}
