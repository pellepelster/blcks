package de.solidblocks.cloud.backend.server

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentDiffJob
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.testsupport.QueryCounter
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.testsupport.seedServerType
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.extension.created
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.ServerStatus
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotBeBlank
import io.kotest.matchers.string.shouldStartWith
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.anyMap
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.mockito.MockitoBean

@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
    properties = [
        "solidblocks.secret-keys.1=insecure-default-secret-key",
        "solidblocks.secret-keys.2=the-rotated-key",
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class ServerServiceTest
    @Autowired
    constructor(
        private val serverService: ServerService,
        private val serverTypeService: ServerTypeService,
        private val providerService: ProviderService,
        private val environmentService: EnvironmentService,
        private val entityStatusService: EntityStatusService,
        private val entityHealthService: EntityHealthService,
        private val queryCounter: QueryCounter,
    ) {
        @MockitoBean
        val jobManager: JobManager = mock()

        @Test
        fun `create provisions a server from the server type in the tenant's default environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")

            val view = serverService.create(fixture.tenant.id, "web-1", serverType.id, fixture.tenant.permissions)

            view.server.name.name shouldBe "web-1"
            view.serverType.name shouldBe ServerTypeName("cx21")
            val server = view.server.shouldBeInstanceOf<EnvironmentServerEntity>()
            server.environment.tenant.id shouldBe fixture.tenant.id
            server.environment.id shouldBe
                environmentService
                    .getDefault(
                        fixture.tenant.id,
                        fixture.tenant.permissions,
                    )!!
                    .id

            val privateKey = modelTestbed.secretsRepository.get(SecretType.ServerSshPrivateKey, view.server.id)!!
            privateKey.secret.keyVersion shouldBe 2
            val privateKeyDecrypted = privateKey.secret.decrypt("the-rotated-key")
            privateKeyDecrypted shouldContain "BEGIN OPENSSH PRIVATE KEY"

            val publicKey = modelTestbed.secretsRepository.get(SecretType.ServerSshPublicKey, view.server.id)!!
            publicKey.secret.keyVersion shouldBe 2
            val publicKeyDecrypted = publicKey.secret.decrypt("the-rotated-key")
            publicKeyDecrypted shouldStartWith "ssh-ed25519 AAAA"

            serverService.sshPrivateKey(view.server.id, adminPermissions()) shouldBe privateKeyDecrypted
            serverService.sshPublicKey(view.server.id, adminPermissions()) shouldBe publicKeyDecrypted

            // The machine's own identity, minted with it: it is installed on the first boot, so
            // there is no moment where a machine answers with a key nobody knows.
            val hostPrivateKey = modelTestbed.secretsRepository.get(SecretType.ServerSshHostPrivateKey, view.server.id)!!
            val hostPrivateKeyDecrypted = hostPrivateKey.secret.decrypt("the-rotated-key")
            hostPrivateKeyDecrypted shouldContain "BEGIN OPENSSH PRIVATE KEY"

            val hostPublicKey = modelTestbed.secretsRepository.get(SecretType.ServerSshHostPublicKey, view.server.id)!!
            val hostPublicKeyDecrypted = hostPublicKey.secret.decrypt("the-rotated-key")
            hostPublicKeyDecrypted shouldStartWith "ssh-ed25519 AAAA"
            serverService.sshHostPublicKey(view.server.id, adminPermissions()) shouldBe hostPublicKeyDecrypted

            // and it is a key of its own, not the one that opens the machine
            hostPrivateKeyDecrypted shouldNotBe privateKeyDecrypted
            hostPublicKeyDecrypted shouldNotBe publicKeyDecrypted

            val apiSecret = modelTestbed.secretsRepository.get(SecretType.ServerApiSecret, view.server.id)!!
            apiSecret.secret.keyVersion shouldBe 2
            val apiSecretDecrypted = apiSecret.secret.decrypt("the-rotated-key")
            apiSecretDecrypted.shouldNotBeBlank()
            serverService.apiSecret(view.server.id, adminPermissions()) shouldBe apiSecretDecrypted
        }

        @Test
        fun `create diffs the environment right away so its network does not wait for the next tick`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")

            serverService.create(fixture.tenant.id, "web-1", serverType.id, fixture.tenant.permissions)

            val scheduled = ArgumentCaptor.forClass(EnvironmentEntity::class.java)
            // the elvises only satisfy kotlin's null checks; mockito records the matchers either way
            verify(jobManager).scheduleOneShot(
                scheduled.capture() ?: fixture.environment,
                eq(EnvironmentDiffJob::class.java) ?: EnvironmentDiffJob::class.java,
                anyMap<String, String>() ?: emptyMap(),
            )
            scheduled.value.id shouldBe fixture.environment.id
        }

        @Test
        fun `sshAccess names the machine's address, the provider's login and the server's key`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")
            val server = serverService.create(fixture.tenant.id, "web-1", serverType.id, fixture.tenant.permissions).server
            serverService.updateIpAddresses(server.id, "192.0.2.10", null, adminPermissions())

            val access = serverService.sshAccess(serverService.getByName(ServerName("web-1"), adminPermissions())!!)

            access.shouldNotBeNull()
            access.host shouldBe "192.0.2.10"
            // the seeded server type sits on the libvirt provider, whose images log in as debian
            access.user shouldBe "debian"
            access.privateKey shouldBe serverService.sshPrivateKey(server.id, adminPermissions())
            // and the identity the machine has to answer with, so the session can pin it
            access.hostPublicKey shouldBe serverService.sshHostPublicKey(server.id, adminPermissions())
        }

        @Test
        fun `sshAccess is null until the machine has an address`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")
            val server = serverService.create(fixture.tenant.id, "web-1", serverType.id, fixture.tenant.permissions).server

            serverService.sshAccess(server).shouldBeNull()
        }

        @Test
        fun `apiToken is the resource id and the api secret of the server`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")
            val server = serverService.create(fixture.tenant.id, "web-1", serverType.id, fixture.tenant.permissions).server

            serverService.apiToken(server.id) shouldBe
                "${server.resourceId.id}:${serverService.apiSecret(server.id, adminPermissions())}"
        }

        @Test
        fun `resolveApiToken returns the server owning the token and null for unknown tokens`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")
            val serverA = serverService.create(fixture.tenant.id, "web-a", serverType.id, fixture.tenant.permissions).server
            val serverB = serverService.create(fixture.tenant.id, "web-b", serverType.id, fixture.tenant.permissions).server

            val tokenA = serverService.apiToken(serverA.id)!!
            val tokenB = serverService.apiToken(serverB.id)!!
            val secretB = serverService.apiSecret(serverB.id, adminPermissions())!!

            serverService.resolveApiToken(tokenA)!!.id shouldBe serverA.id
            serverService.resolveApiToken(tokenB)!!.id shouldBe serverB.id

            // the secret of one server under the resource id of another
            serverService.resolveApiToken("${serverA.resourceId.id}:$secretB") shouldBe null
            serverService.resolveApiToken("${serverA.resourceId.id}:wrong") shouldBe null
            serverService.resolveApiToken("unknown00000:$secretB") shouldBe null
        }

        @Test
        fun `resolveApiToken refuses a token that is not a resource id and a secret`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")
            val server = serverService.create(fixture.tenant.id, "web-1", serverType.id, fixture.tenant.permissions).server
            val secret = serverService.apiSecret(server.id, adminPermissions())!!

            listOf("", secret, ":$secret", "${server.resourceId.id}:", server.resourceId.id).forEach {
                serverService.resolveApiToken(it) shouldBe null
            }
        }

        /**
         * The server type arrives on the request, so a value the tenant cannot resolve is invalid
         * input and not a broken invariant: it is a validation error on the field it came in on,
         * which `ApiExceptionHandler` answers as 400. An `IllegalArgumentException` would be a 500,
         * although `ServersController.create` documents a 400 for this.
         */
        @Test
        fun `create rejects an unknown server type as a validation error on its field`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serverService.create(fixture.tenant.id, "web-1", ServerTypeId(newId()), fixture.tenant.permissions)
                }

            exception.errors shouldHaveSize 1
            exception.errors.first().code shouldBe ErrorCodes.INVALID_VALUE
            exception.errors.first().field shouldBe ServerService.SERVER_TYPE_FIELD

            serverService.list(fixture.tenant.id, fixture.tenant.permissions) shouldHaveSize 0
        }

        @Test
        fun `create holds a typed name to the api's rules, not only the model's`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")

            listOf("Web.1", "w1", "web_1").forEach { name ->
                val exception =
                    shouldThrow<ValidationErrorsException> {
                        serverService.create(fixture.tenant.id, name, serverType.id, fixture.tenant.permissions)
                    }
                exception.errors.map { it.field } shouldBe listOf("name")
            }

            serverService.list(fixture.tenant.id, fixture.tenant.permissions) shouldHaveSize 0
        }

        @Test
        fun `createForDeployment creates the server in the given environment under a derived unique name`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.resourceGroupFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")
            val service =
                modelTestbed.servicesRepository.create(
                    fixture.resourceGroup.id,
                    randomName("service"),
                    "pages",
                    adminPermissions(),
                )
            val otherEnvironment =
                modelTestbed.environmentsRepository
                    .create(
                        tenant = fixture.tenant.id,
                        name = randomName("environment"),
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()

            // the pair the machine is created for; its wireguard identity is scoped to it
            val serviceEnvironment =
                modelTestbed.serviceEnvironmentsRepository.create(service.id, otherEnvironment.id, adminPermissions())

            val view =
                serverService.createForDeployment(
                    otherEnvironment,
                    service,
                    serverType.id,
                    serviceEnvironment,
                    fixture.tenant.permissions,
                )

            val server = view.server.shouldBeInstanceOf<EnvironmentServerEntity>()
            server.environment.id shouldBe otherEnvironment.id
            server.name.name shouldBe ModelConstants.serverName(otherEnvironment.tenant.name, otherEnvironment.name, service.name)
            server.name.name shouldBe
                "${fixture.tenant.name.name}-${otherEnvironment.name.name}-${service.name.name}-default-0"
            modelTestbed.secretsRepository.get(SecretType.ServerSshPrivateKey, server.id).shouldNotBeNull()
            modelTestbed.secretsRepository.get(SecretType.ServerApiSecret, server.id).shouldNotBeNull()
            // the identity a replacement machine has to come up with again, so it hangs off the
            // placement slot rather than off this machine
            val slot = modelTestbed.serviceEnvironmentServersRepository.getByServer(server.id).shouldNotBeNull()
            modelTestbed.secretsRepository
                .get(SecretType.ServerWireguardPrivateKey, slot.id)
                .shouldNotBeNull()
        }

        /**
         * The console paints both, so the read model has to carry them. They are recorded against
         * the server's id by the jobs rather than held on the entity, which is why the view looks
         * them up instead of reading them off it - see [ServerView.status].
         */
        @Test
        fun `the view carries what the jobs recorded for the server`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")
            val created = serverService.create(fixture.tenant.id, "web-a", serverType.id, fixture.tenant.permissions)

            // the status is bound to the entity that declares it, so it is written through the
            // environment server rather than through the id
            entityStatusService.updateStatus(
                created.server.shouldBeInstanceOf<EnvironmentServerEntity>(),
                ServerStatus.error,
            )
            entityHealthService.updateStatus(created.server.id, HealthStatus.unhealthy)

            val view = serverService.get(created.server.id, fixture.tenant.permissions).shouldNotBeNull()
            view.status shouldBe ServerStatus.error
            view.health shouldBe HealthStatus.unhealthy
        }

        /** Nothing has run against a server that was just created, so it reads as unknown. */
        @Test
        fun `the view of a server nothing has run against reads as unknown`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")
            val created = serverService.create(fixture.tenant.id, "web-a", serverType.id, fixture.tenant.permissions)

            val view = serverService.get(created.server.id, fixture.tenant.permissions).shouldNotBeNull()
            view.status shouldBe ServerStatus.unknown
            view.health shouldBe HealthStatus.unknown
        }

        /**
         * A listing reads the statuses and the healths of all its servers once and indexes them,
         * so each server has to get its own back out of that index, not its neighbour's.
         */
        @Test
        fun `a listing carries the status and health of each of its servers`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")
            val failing = serverService.create(fixture.tenant.id, "web-a", serverType.id, fixture.tenant.permissions)
            val pending = serverService.create(fixture.tenant.id, "web-b", serverType.id, fixture.tenant.permissions)
            serverService.create(fixture.tenant.id, "web-c", serverType.id, fixture.tenant.permissions)

            entityStatusService.updateStatus(failing.server.shouldBeInstanceOf<EnvironmentServerEntity>(), ServerStatus.error)
            entityHealthService.updateStatus(failing.server.id, HealthStatus.unhealthy)
            entityStatusService.updateStatus(pending.server.shouldBeInstanceOf<EnvironmentServerEntity>(), ServerStatus.pending)
            entityHealthService.updateStatus(pending.server.id, HealthStatus.healthy)

            val views = serverService.list(fixture.tenant.id, fixture.tenant.permissions).associateBy { it.server.name.name }

            views.keys shouldBe setOf("web-a", "web-b", "web-c")
            views.getValue("web-a").status shouldBe ServerStatus.error
            views.getValue("web-a").health shouldBe HealthStatus.unhealthy
            views.getValue("web-b").status shouldBe ServerStatus.pending
            views.getValue("web-b").health shouldBe HealthStatus.healthy
            views.getValue("web-c").status shouldBe ServerStatus.unknown
            views.getValue("web-c").health shouldBe HealthStatus.unknown
            views.values.map { it.environment?.id }.toSet() shouldBe setOf(failing.environment.shouldNotBeNull().id)
        }

        /**
         * The console pages the servers, and a page of two hundred must not cost eight hundred
         * reads: what a view carries beside its server is read once for the page. Pinned by
         * comparing a small page with a larger one rather than by a number, so a read added to
         * the page as a whole does not fail it.
         */
        @Test
        fun `a page costs the same reads however many servers it holds`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")
            serverService.create(fixture.tenant.id, "web-0", serverType.id, fixture.tenant.permissions)

            val (one, readsForOne) =
                queryCounter.counting { serverService.page(fixture.tenant.id, fixture.tenant.permissions, 0, 10) }
            repeat(3) { serverService.create(fixture.tenant.id, "web-${it + 1}", serverType.id, fixture.tenant.permissions) }
            val (four, readsForFour) =
                queryCounter.counting { serverService.page(fixture.tenant.id, fixture.tenant.permissions, 0, 10) }

            one.items shouldHaveSize 1
            four.items shouldHaveSize 4
            readsForFour shouldBe readsForOne
        }

        @Test
        fun `list returns only the caller's tenant servers enriched with the server type`(modelTestbed: ModelTestbed) {
            val fixtureA = modelTestbed.tenantFixture()
            val fixtureB = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")
            serverService.create(fixtureA.tenant.id, "web-a", serverType.id, fixtureA.tenant.permissions)
            serverService.create(fixtureB.tenant.id, "web-b", serverType.id, fixtureB.tenant.permissions)

            val servers = serverService.list(fixtureA.tenant.id, fixtureA.tenant.permissions)

            servers shouldHaveSize 1
            servers.single().serverType.cpus shouldBe 2
            servers
                .single()
                .serverType.provider.type shouldBe "libvirt"
        }

        /**
         * A destroyed machine has no status, no health and nothing left to report, so the console
         * does not list it. One that is only being destroyed is still there and stays listed.
         */
        @Test
        fun `list leaves out a destroyed machine and keeps one that is being destroyed`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")
            val gone = serverService.create(fixture.tenant.id, "web-gone", serverType.id, fixture.tenant.permissions)
            val going = serverService.create(fixture.tenant.id, "web-going", serverType.id, fixture.tenant.permissions)

            serverService.requestDeletion(gone.server.id, adminPermissions()).shouldNotBeNull()
            serverService.markDeleted(gone.server.shouldBeInstanceOf<EnvironmentServerEntity>(), emptyList())
            serverService.requestDeletion(going.server.id, adminPermissions()).shouldNotBeNull()

            serverService.list(fixture.tenant.id, fixture.tenant.permissions).map { it.server.id } shouldBe
                listOf(going.server.id)

            // the row of the destroyed machine stays: its slot and its activity log point back to it
            serverService.get(gone.server.id, adminPermissions()).shouldNotBeNull()
        }
    }
