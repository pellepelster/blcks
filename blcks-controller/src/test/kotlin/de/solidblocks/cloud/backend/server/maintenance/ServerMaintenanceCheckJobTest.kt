package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.core.secret.SecretService
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.reset
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.quartz.JobDataMap
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.bean.override.mockito.MockitoBean

@BackendServiceTest
// the test runs the job itself, and asserts what it kept
@DisableJobs
class ServerMaintenanceCheckJobTest
    @Autowired
    constructor(
        private val job: ServerMaintenanceCheckJob,
        private val serverService: ServerService,
        private val secretService: SecretService,
        private val entityHealthService: EntityHealthService,
        private val store: ServerMaintenanceStateStore,
    ) {
        @MockitoBean
        val check: ServerMaintenanceCheck = mock()

        @BeforeEach
        fun resetCheck() = reset(check)

        @Test
        fun `keeps what the check of the server found`(modelTestbed: ModelTestbed) {
            val server = reachableServer(modelTestbed)
            val access = serverService.sshAccess(server).shouldNotBeNull()
            val result = ServerMaintenanceResult.Checked(NeedrestartParser.parse("NEEDRESTART-KSTA: 3\n"))
            `when`(check.check(access)).thenReturn(result)

            job.executeForEntity(server, JobDataMap()) shouldBe true

            store.get(server.id).shouldNotBeNull().result shouldBe result
        }

        /** The health check reports a server that cannot be reached; this job does not fail. */
        @Test
        fun `keeps a failed check and does not fail the job`(modelTestbed: ModelTestbed) {
            val server = reachableServer(modelTestbed)
            `when`(check.check(serverService.sshAccess(server)!!)).thenReturn(ServerMaintenanceResult.Failed("down"))

            job.executeForEntity(server, JobDataMap()) shouldBe true

            store.get(server.id).shouldNotBeNull().result shouldBe ServerMaintenanceResult.Failed("down")
        }

        @Test
        fun `keeps a server without needrestart as not installed`(modelTestbed: ModelTestbed) {
            val server = reachableServer(modelTestbed)
            `when`(check.check(serverService.sshAccess(server)!!)).thenReturn(ServerMaintenanceResult.NotInstalled)

            job.executeForEntity(server, JobDataMap())

            store.get(server.id).shouldNotBeNull().result shouldBe ServerMaintenanceResult.NotInstalled
        }

        @Test
        fun `a server without ssh access is not checked`(modelTestbed: ModelTestbed) {
            val server = modelTestbed.serviceFixture().server

            job.executeForEntity(server, JobDataMap()) shouldBe true

            verifyNoInteractions(check)
            store.get(server.id).shouldBeNull()
        }

        @Test
        fun `a server that was never healthy is skipped until it was`(modelTestbed: ModelTestbed) {
            val server = modelTestbed.serviceFixture().server

            job.skipReason(server).shouldNotBeNull()

            entityHealthService.updateStatus(server.id, HealthStatus.healthy)

            job.skipReason(server).shouldBeNull()
        }

        /** A server with an address, a login key and a pinned host key, which is what [ServerService.sshAccess] needs. */
        private fun reachableServer(modelTestbed: ModelTestbed): EnvironmentServerEntity {
            val server = modelTestbed.serviceFixture().server
            serverService.updateIpAddresses(server.id, "192.0.2.10", null, adminPermissions())
            secretService.create(SecretType.ServerSshPrivateKey, server.id, "private-key")
            secretService.create(SecretType.ServerSshHostPublicKey, server.id, "ssh-ed25519 AAAA")
            return modelTestbed.environmentServersRepository.get(server.id, adminPermissions())!!
        }
    }
