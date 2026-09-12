package de.solidblocks.cloud.ansible

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlMatching
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import de.solidblocks.base.schedule.Schedule
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.roles.ResticBackupRole
import de.solidblocks.cloud.ansible.roles.ResticS3Config
import de.solidblocks.infra.test.SolidblocksTest
import de.solidblocks.infra.test.SolidblocksTestContext
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.DayOfWeek
import java.time.LocalTime

/**
 * The role applied twice to one machine: two jobs that back up different directories on schedules
 * of their own, into repositories of their own, and either one restored without the other.
 */
@ExtendWith(SolidblocksTest::class)
@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
class AnsibleResticBackupTest {
    private val wiremock = WireMockServer(options().dynamicPort())

    private val notifyUrl get() = "http://localhost:${wiremock.port()}/ansible/events"

    @BeforeEach
    fun startNotifyEndpoint() {
        wiremock.start()
        wiremock.stubFor(post(urlMatching(".*")).willReturn(aResponse().withStatus(200)))
    }

    @AfterEach
    fun stopNotifyEndpoint() {
        wiremock.stop()
    }

    private fun s3(bucket: String) =
        ResticS3Config(
            bucket = bucket,
            key = System.getenv("AWS_ACCESS_KEY_ID"),
            keySecret = System.getenv("AWS_SECRET_ACCESS_KEY"),
            region = System.getenv("AWS_REGION"),
        )

    // One bucket for both jobs: the repository path carries the job name, so they cannot write
    // into one repository. The passwords differ, so neither password opens the other repository.
    private fun documents(bucket: String) =
        ResticBackupRole(
            jobName = "documents",
            paths = listOf(DOCUMENTS),
            password = "documents-secret",
            s3 = s3(bucket),
            schedule = Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(1, 0)),
        )

    private fun pictures(bucket: String) =
        ResticBackupRole(
            jobName = "pictures",
            paths = listOf(PICTURES),
            password = "pictures-secret",
            s3 = s3(bucket),
            schedule = Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(2, 0)),
        )

    private fun apply(
        vm: LibvirtWrapper.LibVirtVm,
        vararg roles: ResticBackupRole,
    ) {
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            roles.toList(),
            notifyUrl,
        )
        // The timers are persistent, so one of them may take a backup of its own while the test
        // works on the repository. Take them out and wait for whatever is still running.
        roles.forEach {
            ssh(vm, "sudo systemctl stop ${it.unit}.timer; while systemctl is-active --quiet ${it.unit}.service; do sleep 2; done")
        }
    }

    /** Takes the backup of one job now, the way its timer would. */
    private fun backup(
        vm: LibvirtWrapper.LibVirtVm,
        job: ResticBackupRole,
    ) = ssh(vm, "sudo systemctl start ${job.unit}.service")

    /** The paths the latest snapshot of [job] holds, which is what the repository of that job keeps. */
    private fun snapshotPaths(
        vm: LibvirtWrapper.LibVirtVm,
        job: ResticBackupRole,
    ): List<String> =
        Json
            .parseToJsonElement(ssh(vm, "sudo ${job.command} snapshots --json --latest 1"))
            .jsonArray
            .flatMap { snapshot -> snapshot.jsonObject["paths"]!!.jsonArray.map { it.jsonPrimitive.content } }

    /** How many snapshots the repository of [job] holds, which a skipped backup must not change. */
    private fun snapshotCount(
        vm: LibvirtWrapper.LibVirtVm,
        job: ResticBackupRole,
    ): Int = Json.parseToJsonElement(ssh(vm, "sudo ${job.command} snapshots --json")).jsonArray.size

    private fun entries(
        vm: LibvirtWrapper.LibVirtVm,
        dir: String,
    ) = ssh(vm, "sudo ls -A $dir | sort | tr '\\n' ' '").trim()

    private fun write(
        vm: LibvirtWrapper.LibVirtVm,
        file: String,
        content: String,
    ) = ssh(vm, "echo $content | sudo tee $file > /dev/null")

    private fun read(
        vm: LibvirtWrapper.LibVirtVm,
        file: String,
    ) = ssh(vm, "sudo cat $file")

    @Test
    fun `backs up two directories on schedules of their own and restores either one alone`(
        context: SolidblocksTestContext,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val bucket = context.aws().createBucket()
        val documents = documents(bucket)
        val pictures = pictures(bucket)

        ssh(vm, "sudo install -d $DOCUMENTS $PICTURES")
        write(vm, "$DOCUMENTS/letter.txt", "a letter")

        // The pictures directory holds nothing and has no snapshot yet: a job that never ran is
        // not a loss, so the run installs it rather than failing on a restore it cannot make.
        apply(vm, documents, pictures)

        ssh(vm, "systemctl show restic-documents.timer --property=TimersCalendar --value") shouldContain
            "Sun *-*-* 01:00:00 UTC"
        ssh(vm, "systemctl show restic-pictures.timer --property=TimersCalendar --value") shouldContain
            "Sun *-*-* 02:00:00 UTC"

        write(vm, "$PICTURES/beach.jpg", "a picture")
        backup(vm, documents)
        backup(vm, pictures)

        // Neither repository knows anything about the other job.
        snapshotPaths(vm, documents) shouldBe listOf(DOCUMENTS)
        snapshotPaths(vm, pictures) shouldBe listOf(PICTURES)

        ssh(vm, "sudo find $DOCUMENTS $PICTURES -mindepth 1 -delete")
        entries(vm, DOCUMENTS) shouldBe ""
        entries(vm, PICTURES) shouldBe ""

        // One job restored, the other one left as it is.
        ssh(vm, "sudo ${documents.command} restore latest --target /")
        read(vm, "$DOCUMENTS/letter.txt") shouldBe "a letter"
        entries(vm, PICTURES) shouldBe ""

        ssh(vm, "sudo ${pictures.command} restore latest --target /")
        read(vm, "$PICTURES/beach.jpg") shouldBe "a picture"

        // A backup taken during a restore would snapshot a directory that is half restored, so the
        // two wait for each other: a backup started while the lock of the job is held takes at
        // least as long as the holder keeps it.
        val waited =
            ssh(
                vm,
                "sudo flock ${documents.lockFile} sleep $LOCK_HELD_SECONDS > /dev/null 2>&1 & " +
                    "sleep 1; start=\$(date +%s); sudo systemctl start ${documents.unit}.service; " +
                    "expr \$(date +%s) - \$start",
            ).toInt()

        waited shouldBeGreaterThanOrEqual LOCK_HELD_SECONDS - 2
    }

    /**
     * What a replacement machine needs: the directory holds nothing, the repository has a snapshot
     * of it, and applying the role brings the data back. The other job keeps what it has, including
     * what was written after its last backup.
     */
    @Test
    fun `restores a directory that holds nothing when the role is applied`(
        context: SolidblocksTestContext,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val bucket = context.aws().createBucket()
        val documents = documents(bucket)
        val pictures = pictures(bucket)

        ssh(vm, "sudo install -d $DOCUMENTS $PICTURES")
        write(vm, "$DOCUMENTS/letter.txt", "a letter")
        write(vm, "$PICTURES/beach.jpg", "a picture")

        apply(vm, documents, pictures)
        backup(vm, documents)
        backup(vm, pictures)

        // Never backed up, so a restore of the pictures job would take it away.
        write(vm, "$PICTURES/forest.jpg", "another picture")
        ssh(vm, "sudo find $DOCUMENTS -mindepth 1 -delete")

        apply(vm, documents, pictures)

        read(vm, "$DOCUMENTS/letter.txt") shouldBe "a letter"
        entries(vm, PICTURES) shouldBe "beach.jpg forest.jpg"
    }

    /**
     * What a machine does between losing its data and being restored. A snapshot of the loss would
     * be the newest one of that path, so the next restore would read it and bring nothing back -
     * which is how a rebuilt controller came back with no tenant data.
     */
    @Test
    fun `takes no snapshot of a path that holds nothing`(
        context: SolidblocksTestContext,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val bucket = context.aws().createBucket()
        val documents = documents(bucket)

        ssh(vm, "sudo install -d $DOCUMENTS")
        write(vm, "$DOCUMENTS/letter.txt", "a letter")

        apply(vm, documents)
        backup(vm, documents)
        snapshotPaths(vm, documents) shouldBe listOf(DOCUMENTS)

        // the data is gone: a replaced volume, or a machine that came back without it
        ssh(vm, "sudo find $DOCUMENTS -mindepth 1 -delete")
        entries(vm, DOCUMENTS) shouldBe ""

        backup(vm, documents)

        // The run says what it did and leaves the repository as it was, so the snapshot that
        // holds the letter is still the newest one - which is what a restore reads.
        ssh(vm, "sudo journalctl -u ${documents.unit}.service --no-pager | tail -20") shouldContain
            "every backup path holds nothing"
        snapshotCount(vm, documents) shouldBe 1

        ssh(vm, "sudo ${documents.command} restore latest --target /")
        read(vm, "$DOCUMENTS/letter.txt") shouldBe "a letter"
    }

    /**
     * One name gives one set of units, one environment file and one repository, so a second job of
     * that name would replace the first without a word.
     */
    @Test
    fun `refuses two jobs of one name on a machine`(
        context: SolidblocksTestContext,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val bucket = context.aws().createBucket()
        val documents = documents(bucket)

        ssh(vm, "sudo install -d $DOCUMENTS $PICTURES")

        shouldThrow<IllegalStateException> {
            apply(vm, documents, documents.copy(paths = listOf(PICTURES)))
        }
    }

    companion object {
        private const val DOCUMENTS = "/srv/documents"

        private const val PICTURES = "/srv/pictures"

        /** How long the test holds the lock of a job while it starts that job's backup. */
        private const val LOCK_HELD_SECONDS = 10
    }
}
