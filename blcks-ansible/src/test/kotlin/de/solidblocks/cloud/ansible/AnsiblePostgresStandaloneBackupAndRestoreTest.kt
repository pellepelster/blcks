package de.solidblocks.cloud.ansible

import com.amazonaws.services.s3.AmazonS3ClientBuilder
import com.amazonaws.services.s3.model.ListObjectsV2Request
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlMatching
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtVmTestbed
import de.solidblocks.cloud.ansible.kotest.acceptSuperuserLogin
import de.solidblocks.cloud.ansible.kotest.containDog
import de.solidblocks.cloud.ansible.kotest.createDogsTable
import de.solidblocks.cloud.ansible.kotest.insertDog
import de.solidblocks.cloud.ansible.kotest.postgresConnection
import de.solidblocks.cloud.ansible.roles.PgbackrestS3Config
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import de.solidblocks.infra.test.SolidblocksTest
import de.solidblocks.infra.test.SolidblocksTestContext
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.ssh.SSHKeyUtils
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.inspectors.forAll
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.should
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNot
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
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
    )

    private fun ssh(
        context: SolidblocksTestContext,
        vm: LibvirtWrapper.LibVirtVm,
    ) = context.ssh(vm.ip, SSHKeyUtils.RSA.loadFromOpenSSH(vm.sshPrivateKey)!!, username = vm.user)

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
                Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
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

        Ansible().applyRoles(Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile), listOf(role), notifyUrl)

        vm.ip.postgresConnection(5432, "rds", "backup-secret").apply {
            createDogsTable()
            insertDog("rex")
        }
        backup(context, vm, instanceId)

        val recreated = testbed.recreate(vm)
        val recreatedHost = Ansible.Host(recreated.ip, recreated.user, recreated.sshPrivateKeyFile)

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

        Ansible().applyRoles(Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile), listOf(role), notifyUrl)

        vm.ip.postgresConnection(5432, "rds", "first-secret").apply {
            createDogsTable()
            insertDog("rex")
        }
        backup(context, vm, instanceId)

        val recreated = testbed.recreate(vm)

        // The restore replaces pg_authid, so the password the role is given now
        // must win over the one captured in the backup.
        Ansible().applyRoles(
            Ansible.Host(recreated.ip, recreated.user, recreated.sshPrivateKeyFile),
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

        Ansible().applyRoles(Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile), listOf(role), notifyUrl)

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
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(role),
            notifyUrl,
        )

        // The role takes the initial full backup itself, so the repository is
        // populated without the test running a backup of its own.
        val prefix = "pgbackrest/$instanceId/${role.version}/"
        val keys = bucketKeys(bucket)

        keys.shouldNotBeEmpty()
        // nothing outside the instance's own prefix, so instances can share a bucket
        keys.forAll { it shouldStartWith prefix }
        keys.any { it.startsWith("${prefix}backup/") } shouldBe true
        keys.any { it.startsWith("${prefix}archive/") } shouldBe true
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
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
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
            Ansible.Host(recreated.ip, recreated.user, recreated.sshPrivateKeyFile),
            listOf(role),
            notifyUrl,
        )

        recreated.ip.postgresConnection(5432, "rds", "backup-secret") should containDog("rex")
    }
}
