package de.solidblocks.cloud.ansible

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlMatching
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtVmTestbed
import de.solidblocks.cloud.ansible.kotest.containDog
import de.solidblocks.cloud.ansible.kotest.createDogsTable
import de.solidblocks.cloud.ansible.kotest.insertDog
import de.solidblocks.cloud.ansible.kotest.postgresConnection
import de.solidblocks.cloud.ansible.roles.PgbackrestS3Config
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import de.solidblocks.infra.test.SolidblocksTest
import de.solidblocks.infra.test.SolidblocksTestContext
import de.solidblocks.provider.libvirt.LibvirtWrapper
import de.solidblocks.ssh.SSHKeyUtils
import io.kotest.matchers.should
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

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

    @Test
    fun testS3Bucket(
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
                pgbackrest =
                    PgbackrestS3Config(
                        bucket = bucket,
                        key = System.getenv("AWS_ACCESS_KEY_ID"),
                        keySecret = System.getenv("AWS_SECRET_ACCESS_KEY"),
                        cipherPass = "backup-cipher-secret",
                        region = System.getenv("AWS_REGION"),
                    ),
            )

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(role),
            notifyUrl,
        )

        // Seed data and back it up to S3.
        vm.ip.postgresConnection(5432, "rds", "backup-secret").apply {
            createDogsTable()
            insertDog("rex")
        }

        val keyPair = SSHKeyUtils.RSA.loadFromOpenSSH(vm.sshPrivateKey)
        val ssh = context.ssh(vm.ip, keyPair!!, username = vm.user)

        ssh.command("sudo -u postgres pgbackrest --stanza=$instanceId --type=full backup").exitCode shouldBe 0

        // Replace the host entirely; the only copy of the data now lives in S3.
        val recreated = testbed.recreate(vm)

        // Re-applying the same role on the fresh host must restore from the backup.
        Ansible().applyRoles(
            Ansible.Host(recreated.ip, recreated.user, recreated.sshPrivateKeyFile),
            listOf(role),
            notifyUrl,
        )

        recreated.ip.postgresConnection(5432, "rds", "backup-secret") should containDog("rex")
    }
}
