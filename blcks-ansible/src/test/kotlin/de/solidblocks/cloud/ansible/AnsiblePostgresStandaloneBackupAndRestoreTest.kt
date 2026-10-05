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

        val prefix = "pgbackrest/$instanceId/${role.version}/"
        val repository = "$prefix${repository(instanceId, role.pgbackrest!!.cipherPass)}/"
        val keys = bucketKeys(bucket)

        keys.shouldNotBeEmpty()
        keys.forAll { it shouldStartWith prefix }
        keys.any { it.startsWith("${repository}backup/") } shouldBe true
        keys.any { it.startsWith("${repository}archive/") } shouldBe true
    }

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

        apply(roleWith(30))

        val wide = ssh(vm, "sudo cat /etc/pgbackrest/conf.d/$instanceId.conf")
        wide shouldContain "repo1-retention-full=6"
        wide shouldContain "repo1-retention-archive=6"
        wide shouldContain "repo1-retention-archive-type=full"
        wide shouldContain "repo1-retention-diff=14"

        backup(context, vm, instanceId)
        backup(context, vm, instanceId)
        backups(vm, instanceId).count { it.first == "full" } shouldBe 3

        apply(roleWith(7))

        val narrow = ssh(vm, "sudo cat /etc/pgbackrest/conf.d/$instanceId.conf")
        narrow shouldContain "repo1-retention-full=2"
        narrow shouldContain "repo1-retention-diff=8"

        backups(vm, instanceId).count { it.first == "full" } shouldBe 2
    }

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
        finalBackup.second shouldNotBeIn initialLabels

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

        backups(vm, instanceId).map { it.first } shouldBe listOf("full")

        vm.ip.postgresConnection(5432, "rds", "backup-secret").apply {
            createDogsTable()
            insertDog("rex")
        }

        Ansible().applyRoles(host, listOf(role.undeployed()), notifyUrl)

        vm.ip shouldNot shouldBeListeningOn(5432)
        backups(vm, instanceId).map { it.first } shouldBe listOf("full", "full")

        Ansible().applyRoles(host, listOf(role.undeployed()), notifyUrl)
        backups(vm, instanceId).map { it.first } shouldBe listOf("full", "full")

        val recreated = testbed.recreate(vm)
        Ansible().applyRoles(
            Ansible.Host(recreated.ip, recreated.user, recreated.sshPrivateKeyFile, recreated.sshHostPublicKey),
            listOf(role),
            notifyUrl,
        )

        recreated.ip.postgresConnection(5432, "rds", "backup-secret") should containDog("rex")
    }

    private fun repository(
        instanceId: String,
        cipherPass: String,
    ) = MessageDigest
        .getInstance("SHA-256")
        .digest("$instanceId:$cipherPass".toByteArray())
        .joinToString("") { "%02x".format(it) }
        .take(12)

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

        val rotated = role.copy(pgbackrest = role.pgbackrest!!.copy(cipherPass = "second-passphrase"))
        Ansible().applyRoles(host, listOf(rotated), notifyUrl)

        repositories(bucket, instanceId, role.version) shouldContainExactlyInAnyOrder
            listOf(repository(instanceId, "first-passphrase"), repository(instanceId, "second-passphrase"))
        backups(vm, instanceId).map { it.first } shouldBe listOf("full")

        bucketKeys(bucket) shouldContainAll underFirstPassphrase

        vm.ip.postgresConnection(5432, "rds", "backup-secret").insertDog("fido")
        backup(context, vm, instanceId)
        backups(vm, instanceId).map { it.first } shouldBe listOf("full", "full")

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
