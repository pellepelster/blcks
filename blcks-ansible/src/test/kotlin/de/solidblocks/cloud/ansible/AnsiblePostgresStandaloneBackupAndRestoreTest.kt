package de.solidblocks.cloud.ansible

import com.amazonaws.services.s3.AmazonS3ClientBuilder
import com.amazonaws.services.s3.model.ListObjectsV2Request
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlMatching
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import de.solidblocks.base.schedule.Schedule
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtVmTestbed
import de.solidblocks.cloud.ansible.kotest.acceptSuperuserLogin
import de.solidblocks.cloud.ansible.kotest.containDog
import de.solidblocks.cloud.ansible.kotest.createDogsTable
import de.solidblocks.cloud.ansible.kotest.insertDog
import de.solidblocks.cloud.ansible.kotest.postgresConnection
import de.solidblocks.cloud.ansible.kotest.shouldBeListeningOn
import de.solidblocks.cloud.ansible.roles.PgbackrestRetention
import de.solidblocks.cloud.ansible.roles.PgbackrestS3Config
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import de.solidblocks.infra.test.SolidblocksTest
import de.solidblocks.infra.test.SolidblocksTestContext
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.ssh.SSHKeyUtils
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.inspectors.forAll
import io.kotest.matchers.collections.shouldBeIn
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.collections.shouldNotBeIn
import io.kotest.matchers.should
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNot
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.LocalTime
import kotlin.time.Duration.Companion.minutes

@ExtendWith(SolidblocksTest::class)
@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
public class AnsiblePostgresStandaloneBackupAndRestoreTest {
    val wiremock = WireMockServer(options().dynamicPort())

    init {
        wiremock.stubFor(post(urlMatching(".*")).willReturn(aResponse().withStatus(200)))
        wiremock.start()
    }

    val notifyUrl = "http://localhost:${wiremock.port()}/ansible/events"

    private fun pgbackrestConfig(
        bucket: String,
        cipherPass: String = "backup-cipher-secret",
    ) = PgbackrestS3Config(
        bucket = bucket,
        key = System.getenv("AWS_ACCESS_KEY_ID"),
        keySecret = System.getenv("AWS_SECRET_ACCESS_KEY"),
        cipherPass = cipherPass,
        region = System.getenv("AWS_REGION"),
        // These tests take their own backups and assert the exact set the repository holds, so the
        // role's timers must not take one while a test runs. The default incremental timer fires at
        // *:30:00 UTC and the differential one daily, either of which adds an unexpected backup and
        // holds the stanza lock (exit code 50). A weekly moment keeps all three out of the way;
        // ScheduledRoleVarsTest covers the defaults.
        fullSchedule = Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(3, 0)),
        diffSchedule = Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(5, 0)),
        incrSchedule = Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(4, 0)),
    )

    private fun ssh(
        context: SolidblocksTestContext,
        vm: LibvirtWrapper.LibVirtVm,
    ) = context.ssh(vm.ip, SSHKeyUtils.loadKey(vm.sshPrivateKey), username = vm.user)

    private fun backup(
        context: SolidblocksTestContext,
        vm: LibvirtWrapper.LibVirtVm,
        instanceId: String,
    ) {
        // A full backup writes the whole cluster to the repository, which outruns the default
        // minute whenever this machine is busy with the other tests' vms.
        ssh(context, vm)
            .command("sudo -u postgres pgbackrest --stanza=$instanceId --type=full backup", timeout = 10.minutes)
            .exitCode shouldBe 0
    }

    private fun bucketKeys(bucket: String): List<String> =
        buildList {
            var listing = AmazonS3ClientBuilder.defaultClient().listObjectsV2(bucket)
            while (true) {
                addAll(listing.objectSummaries.map { it.key })
                if (!listing.isTruncated) break
                listing =
                    AmazonS3ClientBuilder.defaultClient().listObjectsV2(
                        ListObjectsV2Request().withBucketName(bucket).withContinuationToken(listing.nextContinuationToken),
                    )
            }
        }

    // Passes the INI-safety assert in the role, so the run gets far enough to
    // fail on the repository being unreadable rather than on validation.
    private val bogusCredentials =
        mapOf(
            "key" to "AKIAIOSFODNN7EXAMPLE",
            "secret" to "wJalrXUtnFEMI-K7MDENG-bPxRfiCYEXAMPLEKEY",
        )

    @Test
    fun `refuses to provision a fresh instance when the repository cannot be read`(
        context: SolidblocksTestContext,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val bucket = context.aws().createBucket()

        val role =
            PostgresStandaloneRole(
                generateTestId(),
                "/data",
                "backup-secret",
                pgbackrest =
                    pgbackrestConfig(bucket).copy(
                        key = bogusCredentials.getValue("key"),
                        keySecret = bogusCredentials.getValue("secret"),
                    ),
            )

        // An unreadable repository is indistinguishable from "no backup yet", so
        // continuing would silently start an empty cluster.
        shouldThrow<IllegalStateException> {
            Ansible().applyRoles(
                Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
                listOf(role),
                notifyUrl,
            )
        }
    }

    @Test
    fun `restores after a first run that failed before the restore happened`(
        context: SolidblocksTestContext,
        testbed: LibVirtVmTestbed,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val bucket = context.aws().createBucket()
        val instanceId = generateTestId()
        val role = PostgresStandaloneRole(instanceId, "/data", "backup-secret", pgbackrest = pgbackrestConfig(bucket))

        Ansible().applyRoles(Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey), listOf(role), notifyUrl)

        vm.ip.postgresConnection(5432, "rds", "backup-secret").apply {
            createDogsTable()
            insertDog("rex")
        }
        backup(context, vm, instanceId)

        val recreated = testbed.recreate(vm)
        val recreatedHost = Ansible.Host(recreated.ip, recreated.user, recreated.sshPrivateKeyFile, recreated.sshHostPublicKey)

        // The first run on the replacement host creates the cluster and then
        // fails, so "the cluster exists" must not be read as "already restored".
        shouldThrow<IllegalStateException> {
            Ansible().applyRoles(
                recreatedHost,
                listOf(
                    role.copy(
                        pgbackrest =
                            role.pgbackrest!!.copy(
                                key = bogusCredentials.getValue("key"),
                                keySecret = bogusCredentials.getValue("secret"),
                            ),
                    ),
                ),
                notifyUrl,
            )
        }

        Ansible().applyRoles(recreatedHost, listOf(role), notifyUrl)

        recreated.ip.postgresConnection(5432, "rds", "backup-secret") should containDog("rex")
    }

    @Test
    fun `applies the configured superuser password after a restore`(
        context: SolidblocksTestContext,
        testbed: LibVirtVmTestbed,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val bucket = context.aws().createBucket()
        val instanceId = generateTestId()
        val role = PostgresStandaloneRole(instanceId, "/data", "first-secret", pgbackrest = pgbackrestConfig(bucket))

        Ansible().applyRoles(Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey), listOf(role), notifyUrl)

        vm.ip.postgresConnection(5432, "rds", "first-secret").apply {
            createDogsTable()
            insertDog("rex")
        }
        backup(context, vm, instanceId)

        val recreated = testbed.recreate(vm)

        // The restore replaces pg_authid, so the password the role is given now
        // must win over the one captured in the backup.
        Ansible().applyRoles(
            Ansible.Host(recreated.ip, recreated.user, recreated.sshPrivateKeyFile, recreated.sshHostPublicKey),
            listOf(role.copy(password = "second-secret")),
            notifyUrl,
        )

        recreated.ip should acceptSuperuserLogin(5432, "second-secret")
        recreated.ip shouldNot acceptSuperuserLogin(5432, "first-secret")
        recreated.ip.postgresConnection(5432, "rds", "second-secret") should containDog("rex")
    }

    @Test
    fun `encrypts the repository contents`(
        context: SolidblocksTestContext,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val bucket = context.aws().createBucket()
        val instanceId = generateTestId()
        val role = PostgresStandaloneRole(instanceId, "/data", "backup-secret", pgbackrest = pgbackrestConfig(bucket))

        Ansible().applyRoles(Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey), listOf(role), notifyUrl)

        ssh(context, vm)
            .command("sudo -u postgres pgbackrest --stanza=$instanceId --output=json info")
            .stdout shouldContain "\"cipher\":\"aes-256-cbc\""

        // backup.info is a plain INI file in an unencrypted repository; here it
        // must be an opaque, OpenSSL framed blob instead.
        val infoKey = bucketKeys(bucket).first { it.endsWith("backup.info") }
        val content = AmazonS3ClientBuilder.defaultClient().getObjectAsString(bucket, infoKey)

        content shouldNotContain "[backrest]"
        content shouldStartWith "Salted__"
    }

    @Test
    fun `keeps the repository under the instance and version specific path in the bucket`(
        context: SolidblocksTestContext,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val aws = context.aws()
        val bucket = aws.createBucket()

        val instanceId = generateTestId()
        val role =
            PostgresStandaloneRole(
                instanceId,
                "/data",
                "backup-secret",
                pgbackrest = pgbackrestConfig(bucket),
            )

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(role),
            notifyUrl,
        )

        // The role takes the initial full backup itself, so the repository is
        // populated without the test running a backup of its own.
        val prefix = "pgbackrest/$instanceId/${role.version}/"
        // below the instance's prefix the role files the repository under the digest of the
        // passphrase it is encrypted with
        val repository = "$prefix${repository(instanceId, role.pgbackrest!!.cipherPass)}/"
        val keys = bucketKeys(bucket)

        keys.shouldNotBeEmpty()
        // nothing outside the instance's own prefix, so instances can share a bucket
        keys.forAll { it shouldStartWith prefix }
        keys.any { it.startsWith("${repository}backup/") } shouldBe true
        keys.any { it.startsWith("${repository}archive/") } shouldBe true
    }

    /**
     * That the recovery window reaches the repository as pgBackRest's own counts, and that a
     * lowered window is applied by the run that lowers it.
     *
     * The second half is the point: pgBackRest expires only at the end of a successful backup, and
     * with weekly full backups the next one is a week away. Without the role's own expire a
     * lowered window would be a promise the repository does not keep until then.
     */
    @Test
    fun `writes the retention of the recovery window and applies a lowered one at once`(
        context: SolidblocksTestContext,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val bucket = context.aws().createBucket()
        val instanceId = generateTestId()

        fun roleWith(windowDays: Int) =
            PostgresStandaloneRole(
                instanceId,
                "/data",
                "backup-secret",
                pgbackrest = pgbackrestConfig(bucket).copy(retention = PgbackrestRetention(windowDays)),
            )

        fun apply(role: PostgresStandaloneRole) =
            Ansible().applyRoles(
                Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
                listOf(role),
                notifyUrl,
            )

        // a month of window on weekly full backups: six full backups, and their WAL with them
        apply(roleWith(30))

        val wide = ssh(vm, "sudo cat /etc/pgbackrest/conf.d/$instanceId.conf")
        wide shouldContain "repo1-retention-full=6"
        wide shouldContain "repo1-retention-archive=6"
        wide shouldContain "repo1-retention-archive-type=full"
        wide shouldContain "repo1-retention-diff=14"

        // The role took the initial full backup, and two more so the lowered window has something
        // to expire: at a window of a week only the newest two full backups may survive.
        backup(context, vm, instanceId)
        backup(context, vm, instanceId)
        backups(vm, instanceId).count { it.first == "full" } shouldBe 3

        apply(roleWith(7))

        val narrow = ssh(vm, "sudo cat /etc/pgbackrest/conf.d/$instanceId.conf")
        narrow shouldContain "repo1-retention-full=2"
        narrow shouldContain "repo1-retention-diff=8"

        // expired by the run itself, not by the next weekly timer
        backups(vm, instanceId).count { it.first == "full" } shouldBe 2
    }

    /** The backups the repository holds for [instanceId], oldest first, as type to label. */
    private fun backups(
        vm: LibvirtWrapper.LibVirtVm,
        instanceId: String,
    ): List<Pair<String, String>> =
        Json
            .parseToJsonElement(ssh(vm, "sudo -u postgres pgbackrest --stanza=$instanceId --output=json info"))
            .jsonArray
            .first()
            .jsonObject
            .getValue("backup")
            .jsonArray
            .map {
                it.jsonObject
                    .getValue("type")
                    .jsonPrimitive.content to
                    it.jsonObject
                        .getValue("label")
                        .jsonPrimitive.content
            }

    @Test
    fun `writes the final backup of an undeployed instance to the s3 repository`(
        context: SolidblocksTestContext,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val bucket = context.aws().createBucket()
        val instanceId = generateTestId()
        val role = PostgresStandaloneRole(instanceId, "/data", "backup-secret", pgbackrest = pgbackrestConfig(bucket))
        val host = Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey)

        Ansible().applyRoles(host, listOf(role), notifyUrl)

        val initialLabels = backups(vm, instanceId).map { it.second }
        initialLabels.size shouldBe 1

        Ansible().applyRoles(host, listOf(role.undeployed()), notifyUrl)

        val finalBackup = backups(vm, instanceId).last()
        finalBackup.first shouldBe "full"
        // a backup the undeploy took, not the initial one read back
        finalBackup.second shouldNotBeIn initialLabels

        // in the bucket itself, not only in what pgbackrest reports: the final backup's own
        // files are objects in S3, under this instance's prefix
        val repository = repository(instanceId, role.pgbackrest!!.cipherPass)
        val prefix = "pgbackrest/$instanceId/${role.version}/$repository/backup/$instanceId/${finalBackup.second}/"
        val keys = bucketKeys(bucket)

        keys.filter { it.startsWith(prefix) }.shouldNotBeEmpty()
        "${prefix}backup.manifest" shouldBeIn keys
    }

    @Test
    fun `takes a final backup of the instance it undeploys`(
        context: SolidblocksTestContext,
        testbed: LibVirtVmTestbed,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val bucket = context.aws().createBucket()
        val instanceId = generateTestId()
        val role = PostgresStandaloneRole(instanceId, "/data", "backup-secret", pgbackrest = pgbackrestConfig(bucket))
        val host = Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey)

        Ansible().applyRoles(host, listOf(role), notifyUrl)

        // the role takes the initial full backup itself, and nothing else has run yet
        backups(vm, instanceId).map { it.first } shouldBe listOf("full")

        // written after that backup, so only a backup the undeploy takes can hold it - this
        // test runs none of its own
        vm.ip.postgresConnection(5432, "rds", "backup-secret").apply {
            createDogsTable()
            insertDog("rex")
        }

        Ansible().applyRoles(host, listOf(role.undeployed()), notifyUrl)

        // stopped, and one more full backup in the repository: the offline one, which is a full
        // backup so it stands on its own
        vm.ip shouldNot shouldBeListeningOn(5432)
        backups(vm, instanceId).map { it.first } shouldBe listOf("full", "full")

        // applied again, as the reconcile loop would: the marker beside the data directory keeps
        // the instance from being backed up in full on every tick
        Ansible().applyRoles(host, listOf(role.undeployed()), notifyUrl)
        backups(vm, instanceId).map { it.first } shouldBe listOf("full", "full")

        // and the final backup is one the instance comes back from: the replacement host starts
        // with no data of its own, so "rex" can only come out of the repository
        val recreated = testbed.recreate(vm)
        Ansible().applyRoles(
            Ansible.Host(recreated.ip, recreated.user, recreated.sshPrivateKeyFile, recreated.sshHostPublicKey),
            listOf(role),
            notifyUrl,
        )

        recreated.ip.postgresConnection(5432, "rds", "backup-secret") should containDog("rex")
    }

    /**
     * The repository directory the role files an instance's stanza under: the digest of the
     * passphrase it is encrypted with, so a rotated passphrase writes elsewhere. Derived here
     * rather than read off the server, so a change in the role fails a test.
     */
    private fun repository(
        instanceId: String,
        cipherPass: String,
    ) = MessageDigest
        .getInstance("SHA-256")
        .digest("$instanceId:$cipherPass".toByteArray())
        .joinToString("") { "%02x".format(it) }
        .take(12)

    /**
     * The distinct repositories the bucket holds for [instanceId] below its instance and version
     * prefix, as their own path segment - one per passphrase the instance has backed up under.
     */
    private fun repositories(
        bucket: String,
        instanceId: String,
        version: Int,
    ): List<String> {
        val prefix = "pgbackrest/$instanceId/$version/"
        return bucketKeys(bucket)
            .filter { it.startsWith(prefix) }
            .map { it.removePrefix(prefix).substringBefore('/') }
            .distinct()
    }

    @Test
    fun `starts a repository of its own when the passphrase is rotated`(
        context: SolidblocksTestContext,
        testbed: LibVirtVmTestbed,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val bucket = context.aws().createBucket()
        val instanceId = generateTestId()
        val role =
            PostgresStandaloneRole(
                instanceId,
                "/data",
                "backup-secret",
                pgbackrest = pgbackrestConfig(bucket, cipherPass = "first-passphrase"),
            )
        val host = Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey)

        Ansible().applyRoles(host, listOf(role), notifyUrl)

        vm.ip.postgresConnection(5432, "rds", "backup-secret").apply {
            createDogsTable()
            insertDog("rex")
        }

        val underFirstPassphrase = bucketKeys(bucket)
        repositories(bucket, instanceId, role.version) shouldBe listOf(repository(instanceId, "first-passphrase"))

        // pgBackRest never re-encrypts what a repository already holds, so an instance handed a
        // rotated passphrase can no longer read the repository it wrote itself. It has to start a
        // repository of its own, or the rotation would end the instance's backups: the run would
        // find a repository it cannot read, and every backup the timers take would fail with it.
        val rotated = role.copy(pgbackrest = role.pgbackrest!!.copy(cipherPass = "second-passphrase"))
        Ansible().applyRoles(host, listOf(rotated), notifyUrl)

        // a repository of its own, holding the first full backup the role takes of a repository
        // that holds none - so the instance is restorable again from the moment it is rotated
        repositories(bucket, instanceId, role.version) shouldContainExactlyInAnyOrder
            listOf(repository(instanceId, "first-passphrase"), repository(instanceId, "second-passphrase"))
        backups(vm, instanceId).map { it.first } shouldBe listOf("full")

        // and what the retired passphrase wrote is untouched: a rotation costs no backup, it only
        // stops the instance from adding to what it can no longer read
        bucketKeys(bucket) shouldContainAll underFirstPassphrase

        // the backups the instance keeps taking land in the new repository as well
        vm.ip.postgresConnection(5432, "rds", "backup-secret").insertDog("fido")
        backup(context, vm, instanceId)
        backups(vm, instanceId).map { it.first } shouldBe listOf("full", "full")

        // and they restore: the replacement host holds no data of its own, so both dogs can only
        // come out of the repository written under the rotated passphrase - "rex" through the full
        // backup the rotating run took of the still running cluster.
        val recreated = testbed.recreate(vm)
        Ansible().applyRoles(
            Ansible.Host(recreated.ip, recreated.user, recreated.sshPrivateKeyFile, recreated.sshHostPublicKey),
            listOf(rotated),
            notifyUrl,
        )

        recreated.ip.postgresConnection(5432, "rds", "backup-secret").apply {
            this should containDog("rex")
            this should containDog("fido")
        }
    }

    @Test
    fun `restores the instance from the repository onto a replacement host`(
        context: SolidblocksTestContext,
        testbed: LibVirtVmTestbed,
        vm: LibvirtWrapper.LibVirtVm,
    ) {
        val aws = context.aws()
        val bucket = aws.createBucket()
        bucket shouldBe "test-${context.testId.lowercase()}"

        val instanceId = generateTestId()
        val role =
            PostgresStandaloneRole(
                instanceId,
                "/data",
                "backup-secret",
                pgbackrest = pgbackrestConfig(bucket),
            )

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(role),
            notifyUrl,
        )

        vm.ip.postgresConnection(5432, "rds", "backup-secret").apply {
            createDogsTable()
            insertDog("rex")
        }

        backup(context, vm, instanceId)

        val recreated = testbed.recreate(vm)

        Ansible().applyRoles(
            Ansible.Host(recreated.ip, recreated.user, recreated.sshPrivateKeyFile, recreated.sshHostPublicKey),
            listOf(role),
            notifyUrl,
        )

        recreated.ip.postgresConnection(5432, "rds", "backup-secret") should containDog("rex")
    }
}
