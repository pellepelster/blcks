package de.solidblocks.cloud.controller.testsupport

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.fasterxml.jackson.databind.JsonNode
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.model.ModelConstants.serverName
import de.solidblocks.cloud.model.ModelConstants.serverResourceName
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.syft.ServerSyftReportsRepository
import de.solidblocks.cloud.model.syft.SyftReportType
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.ansible.AnsibleRolesProvisioner
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.ssh.ensureCommand
import de.solidblocks.syft.Sbom
import de.solidblocks.syft.SbomParser
import io.kotest.matchers.collections.shouldContainAnyOf
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.slf4j.LoggerFactory
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds
import java.time.temporal.ChronoUnit
import java.util.UUID
import ch.qos.logback.classic.Logger as LogbackLogger

/**
 * Everything a service type's deployment path needs that is not about the type: registering a
 * tenant, seeding a provider and its server types the way `mise dev:seed` does, rolling a service
 * out onto a real machine and waiting for it to come up, and destroying that machine afterwards.
 * What each type does before and after - what it uploads, what it asserts once the machine
 * answers - belongs to the subclass.
 *
 * Every call goes through the real security chain - the admin calls with the admin token, the
 * tenant calls with a signed bearer token whose keys come from a local jwk set (see
 * [IntegrationAuth]). No keycloak is involved, and nothing about token validation is relaxed.
 *
 * The concrete test carries the spring test annotations and claims its own port: two tests in one
 * jvm are two contexts, and both would otherwise listen on the same one.
 */
abstract class ServiceDeploymentIntegrationTestBase(
    private val port: Int,
    private val tenantService: TenantService,
    private val deploymentService: DeploymentService,
    private val serverService: ServerService,
    private val entityHealthService: EntityHealthService,
    private val ansibleEventsRepository: AnsibleEventsRepository,
    // the stand-in from BackendServiceTestConfiguration; registering only has to get a
    // subject and a group id back, which is all of keycloak this path touches
    private val keycloakManager: KeycloakManager,
) {
    companion object {
        /** Statuses a deployment reads while its apply has not finished yet. */
        private val UNSETTLED = DeploymentStatus.IN_PROGRESS + DeploymentStatus.unknown

        @JvmStatic
        @DynamicPropertySource
        fun security(registry: DynamicPropertyRegistry) {
            // the only thing standing in for keycloak: where the decoder fetches its keys
            registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { IntegrationAuth.jwkSetUri() }
            registry.add("solidblocks.admin.token") { IntegrationAuth.ADMIN_TOKEN }
        }

        /**
         * Where the api answers, for the port a subclass claimed. The callback plugin runs on the
         * control node - this machine, beside the test - not on the machine being provisioned, so
         * localhost is right; what the default gets wrong here is only the port.
         *
         * A test whose machine has to reach the api itself needs the address of a bridge instead
         * (see `LibVirtStack.properties`), because localhost on that machine is that machine.
         */
        fun baseAddress(port: Int) = "localhost:$port"

        /** Issuer and audience the real decoder enforces, from the same properties it reads. */
        private const val ISSUER = "http://localhost:8081/realms/blcks"

        private const val CLIENT_ID = "blcks-frontend"
    }

    /** The name of the server type the deployment lands on, seeded by [seedServerTypes]. */
    protected abstract val serverTypeName: String

    /** Registers the provider through the admin api, the way `mise dev:seed` does. */
    protected abstract fun seedProvider(admin: ApiClient)

    /** Registers the provider's server types, [serverTypeName] among them. */
    protected abstract fun seedServerTypes(admin: ApiClient)

    /** Whether the machine called [name] exists at the provider. */
    protected abstract fun machineExists(name: String): Boolean

    /** Removes the machine called [name] and whatever was created beside it. */
    protected abstract fun destroyMachine(name: String)

    /**
     * Removes what a rollout left at the provider besides its machine - a published name, say.
     * Called for every deployment the test made, whether or not it came up, so a provider that
     * has nothing of the kind can leave this alone.
     */
    protected open fun destroyDeploymentResources(deployment: DeploymentEntity) {
    }

    /**
     * Set as soon as a name is known, so cleanup runs even if the wait times out. A set rather
     * than one name: a test that links two services deploys two machines, and both have to go.
     */
    private val createdServers = linkedSetOf<String>()

    /** The deployments the test made, for the same reason and at the same moment as the machines. */
    private val createdDeployments = mutableListOf<DeploymentEntity>()

    /** Every line the ansible provisioner logged, the playbook's own output included. */
    private val ansibleLog = ListAppender<ILoggingEvent>()

    private fun baseUrl() = "http://localhost:$port"

    protected fun adminApi() = ApiClient(baseUrl(), "Admin ${IntegrationAuth.ADMIN_TOKEN}")

    /**
     * The converter resolves the user by the token's subject and checks that it belongs to the
     * tenant the groups name, so the token carries the very sub the tenant was registered with.
     *
     * Signed per request rather than once for the client: a deploy polls this client for as long
     * as a machine takes to come up, which outlasts the token by a wide margin - one minted up
     * front expires half way through the wait and turns the next poll into a 401.
     */
    protected fun tenantApi(registered: RegisteredTenant): ApiClient =
        ApiClient(baseUrl()) {
            "Bearer ${IntegrationAuth.tenantToken(
                registered.subject,
                registered.tenant.name.name,
                ISSUER,
                CLIENT_ID,
            )}"
        }

    protected data class RegisteredTenant(
        val tenant: TenantEntity,
        val subject: String,
    )

    /** A service rolled out onto a machine that came up, as the api and the model see it. */
    protected data class Deployed(
        /** The deployment response, for a caller asserting on what the api reported. */
        val response: JsonNode,
        val deployment: DeploymentEntity,
        val server: BaseServerEntity,
    )

    /**
     * Registers through the admin API, the same call `blcks tenant register` makes. Keycloak is
     * mocked, so this exercises everything below it: the user, the tenant, its default resource
     * group and its default environment.
     */
    protected fun registerTenant(): RegisteredTenant {
        val subject = keycloakManager.stubRegistration()

        val name = randomName("tenant")
        adminApi()
            .post(
                "/api/v1/admin/register",
                mapOf("name" to name, "email" to "$name@blcks.local", "password" to "password1"),
            ).successful()

        return RegisteredTenant(
            tenantService.getByName(TenantName(name), adminPermissions()).shouldNotBeNull(),
            subject,
        )
    }

    /** The tenant's environments, as the api lists them. */
    protected fun environments(api: ApiClient): List<JsonNode> =
        api
            .get("/api/v1/environments")
            .successful()
            .json()
            .toList()

    /**
     * The environment the tenant was registered with - the one every deployment lands in unless a
     * test names another. Read by the flag rather than by being the only one, so it stays the
     * right answer for a test that added an environment of its own.
     */
    protected fun defaultEnvironment(api: ApiClient): JsonNode = environments(api).single { it["publicDefault"].asBoolean() }

    /**
     * Adds an environment to the tenant through the api, the way the console does. Only the name
     * is chosen; what the environment carries - its keys, its certificate authorities, its bucket
     * and its jobs - the controller creates with it.
     */
    protected fun createEnvironment(
        api: ApiClient,
        name: String,
    ): JsonNode = api.post("/api/v1/environments", mapOf("name" to name)).successful().json()

    /**
     * Deploys [service] into [environment] onto a server of [serverTypeName], and returns once the
     * machine is up, the roles have run and the controller can reach it. From the post on, the
     * jobs take over: the deployment's diff finds the machine missing at the provider, schedules
     * the apply, and the apply creates and boots it.
     *
     * [environment] defaults to the tenant's default one; a test that deploys somewhere else
     * passes what [createEnvironment] returned.
     */
    protected fun deploy(
        api: ApiClient,
        tenant: TenantEntity,
        service: JsonNode,
        environment: JsonNode = defaultEnvironment(api),
    ): Deployed {
        val serviceId = service["id"].asText()

        val serverType =
            api
                .get("/api/v1/server-types")
                .successful()
                .json()
                .single { it["name"].asText() == serverTypeName }
        val deployment =
            api
                .post(
                    "/api/v1/deployments",
                    mapOf(
                        "service" to serviceId,
                        "environment" to environment["id"].asText(),
                        "version" to null,
                        "serverType" to serverType["id"].asText(),
                    ),
                ).successful()
                .json()

        deployment["service"]["id"].asText() shouldBe serviceId
        deployment["environment"]["id"].asText() shouldBe environment["id"].asText()

        // the deployment owns its server, named after the pair it belongs to
        val server = deployment["server"].shouldNotBeNull()
        server["name"].asText() shouldBe
            serverName(
                TenantName(tenant.name.name),
                EnvironmentName(environment["name"].asText()),
                ServiceName(service["name"].asText()),
            )

        // What the machine is called at its provider, from the one function that decides
        // that - the api reports the display name, which is a different string. Registered
        // for cleanup as soon as it is known, before the wait: the apply runs on its own
        // schedule, so a failure below can still leave a machine behind.
        val deploymentEntity =
            deploymentService
                .get(DeploymentId(UUID.fromString(deployment["id"].asText())), adminPermissions())
                .shouldNotBeNull()
        val machineName =
            serverResourceName(
                deploymentEntity.environment,
                deploymentEntity.server.shouldNotBeNull(),
            )
        createdServers.add(machineName)
        createdDeployments.add(deploymentEntity)

        await atMost ofMinutes(5) withPollInterval ofSeconds(5) until {
            machineExists(machineName)
        }

        // The machine existing is not the service having been provisioned, and neither is the
        // first recap to appear: the server's own apply runs the common role over ssh and
        // upgrades the whole system, and only afterwards does the deployment's apply put the
        // service's roles on the machine. What tells the two runs apart is the deployment's own
        // status, which leaves `working` once its apply is through.
        val settled =
            await
                .atMost(ofMinutes(15))
                .pollInterval(ofSeconds(10))
                .until({ deploymentStatus(api, deployment) }, { it !in UNSETTLED })

        settled shouldBe DeploymentStatus.idle

        // Ansible's own recap of that run - the roles now diff against the recorded outcome of
        // the previous run, but the recap is the primary evidence that they ran.
        val recap = ansibleRecap(machineName).shouldNotBeNull()
        recap shouldContain "unreachable=0"
        recap shouldContain "failed=0"

        // The apply wrote the machine's address back to the server entity - which is where the
        // health check and everything else learns how to reach it.
        val provisioned =
            serverService
                .get(ServerId(UUID.fromString(server["id"].asText())), adminPermissions())
                .shouldNotBeNull()
                .server
        provisioned.ipAddressV4.shouldNotBeNull()

        // And with the address known the health check can reach the machine - per-server key,
        // the provider's login - which is the whole chain the write-back exists for.
        await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
            entityHealthService.latest(provisioned.id)?.status == HealthStatus.healthy
        }

        // The machine reported what it did back over the api, and the controller filed it: the
        // callback authenticated as the server, the metadata named this deployment, and one
        // run put everything under a single run id.
        val recorded = ansibleEventsRepository.list(DeploymentResourceId(deployment["resourceId"].asText()))
        recorded.shouldNotBeEmpty()
        recorded.map { it.provisionerRunResourceId }.toSet() shouldHaveSize 1
        // stored as it arrived, not as the parser understood it
        recorded.map { it.event }.any { it.contains("play_start") } shouldBe true

        return Deployed(deployment, deploymentEntity, provisioned)
    }

    /**
     * Asks for the deployment to be deleted, the way the console's Delete does, and waits until
     * the controller says the delete went through: `deleted` set on the row, which the destroy
     * job sets once every resource it could take down is gone. Returns the row as it is then.
     *
     * What the machine no longer answers with is the caller's to assert - it differs per service
     * type - and so is the activity log: a test that induced a failure earlier cannot assert an
     * empty one afterwards. The machine itself stays: it is the pair's, not the deployment's.
     */
    protected fun deleteDeployment(
        api: ApiClient,
        deployed: Deployed,
    ): JsonNode {
        val id = deployed.response["id"].asText()

        val requested = api.delete("/api/v1/deployments/$id").successful().json()
        requested.hasNonNull("deletionRequested") shouldBe true
        requested.hasNonNull("deleted") shouldBe false

        // The destroy job runs on the diff interval and takes as long as taking the roles off
        // the machine does - a postgres instance backs itself up one last time before it is
        // done, which is a full backup to the environment's bucket.
        return await
            .atMost(ofMinutes(10))
            .pollInterval(ofSeconds(5))
            .until({ api.get("/api/v1/deployments/$id").successful().json() }, { it.hasNonNull("deleted") })
    }

    /**
     * Waits for the deployment's own health check to report healthy, which is the whole chain the
     * check hangs off: the job was scheduled because the type declares a check, the machine had
     * been healthy at least once so the parent gate let it run, the context opened an ssh session
     * to the machine, and the type's probe reached the service through a forwarded port.
     *
     * It is not immediate after the service answers: the check runs on its own interval, and a
     * run that found the service still booting backs off to the failed interval before the next.
     */
    protected fun awaitDeploymentHealthy(deployed: Deployed) {
        await atMost ofMinutes(3) withPollInterval ofSeconds(5) until {
            entityHealthService.latest(deployed.deployment.id)?.status == HealthStatus.healthy
        }
    }

    protected fun httpGet(
        url: String,
        accept: String? = null,
    ): HttpResponse<String> =
        HttpClient
            .newBuilder()
            .connectTimeout(ofSeconds(5))
            .build()
            .send(
                HttpRequest
                    .newBuilder(URI(url))
                    .timeout(ofSeconds(5))
                    .apply { accept?.let { header("Accept", it) } }
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )

    /** What the api reports as the status of [deployment] right now. */
    private fun deploymentStatus(
        api: ApiClient,
        deployment: JsonNode,
    ) = DeploymentStatus.valueOf(
        api
            .get("/api/v1/deployments/${deployment["id"].asText()}")
            .successful()
            .json()["status"]
            .asText(),
    )

    /**
     * The playbook's own summary line for [server], from what the provisioner logged - the
     * roles leave nothing queryable behind, so what ansible reported is the evidence that they
     * ran. Null until a run finishes.
     */
    private fun ansibleRecap(server: String): String? =
        runCatching { ansibleLog.list.toList() }
            .getOrDefault(emptyList())
            .map { it.formattedMessage }
            .lastOrNull { it.startsWith("[$server] ") && it.contains("unreachable=") && it.contains("failed=") }

    @BeforeEach
    fun captureAnsibleOutput() {
        ansibleLog.start()
        (LoggerFactory.getLogger(AnsibleRolesProvisioner::class.java) as LogbackLogger).addAppender(ansibleLog)
    }

    @AfterEach
    fun stopCapturingAnsibleOutput() {
        (LoggerFactory.getLogger(AnsibleRolesProvisioner::class.java) as LogbackLogger).detachAppender(ansibleLog)
        ansibleLog.stop()
    }

    /**
     * The apply creates a real machine, so it goes even when the test failed before asserting -
     * one left behind bills or keeps its disk until somebody notices, and nothing else will
     * clean it up.
     */
    @AfterEach
    fun destroyCreatedServers() {
        val names = createdServers.toList()
        createdServers.clear()
        val deployments = createdDeployments.toList()
        createdDeployments.clear()

        deployments.forEach { destroyDeploymentResources(it) }

        names.forEach { name ->
            if (machineExists(name)) {
                destroyMachine(name)
            }
        }
    }

    /**
     * Makes the machine report the SBOM of what it has installed, and waits until both formats
     * arrived.
     *
     * The report follows the update rather than a schedule of its own, so the update is what
     * starts it here too: this runs the unattended-upgrades unit and lets its `OnSuccess` start
     * the report, which is the path a machine takes on its own. Nothing is stubbed - the machine
     * posts over the bridge to this controller, authenticated with the api secret of its server,
     * and the rows come back out of the repository.
     */
    protected fun verifySbomReported(
        server: BaseServerEntity,
        serverSyftReportsRepository: ServerSyftReportsRepository,
    ) {
        val access = serverService.sshAccess(server).shouldNotBeNull()
        SSHClient(
            access.host,
            SSHKeyUtils.loadKey(access.privateKey),
            HostVerification.Pinned(access.hostPublicKey),
            username = access.user,
        ).use { it.ensureCommand("sudo systemctl start apt-daily-upgrade.service") }

        // syft reads the package database and posts twice, which takes seconds rather than the
        // minutes a machine takes to come up - but the unit runs after the upgrade returns
        await atMost ofMinutes(5) withPollInterval ofSeconds(5) until {
            serverSyftReportsRepository.list(server.id).map { it.type }.toSet() ==
                setOf(SyftReportType.CYCLONEDX, SyftReportType.SPDX)
        }

        val reports = serverSyftReportsRepository.list(server.id).associateBy { it.type }

        // each row holds the document the machine wrote, and each parses as the format it is filed
        // under - so what was stored is a real SBOM and not whatever the machine happened to post
        val cycloneDx =
            SbomParser.parse(reports.getValue(SyftReportType.CYCLONEDX).report).shouldBeInstanceOf<Sbom.CycloneDx>()
        cycloneDx.bom.allComponents.map { it.name } shouldContainAnyOf listOf("bash", "dpkg")

        val spdx = SbomParser.parse(reports.getValue(SyftReportType.SPDX).report).shouldBeInstanceOf<Sbom.Spdx>()
        spdx.document.packages.map { it.name } shouldContainAnyOf listOf("bash", "dpkg")

        // the row is timed by the scan and not by the moment the controller wrote it. Compared by
        // the second: postgres keeps microseconds, and what syft writes need not be that exact.
        reports.values.forEach {
            val scanned = SbomParser.parse(it.report).timestamp.shouldNotBeNull()
            it.reportCreated.truncatedTo(ChronoUnit.SECONDS) shouldBe scanned.truncatedTo(ChronoUnit.SECONDS)
        }

        // one scan wrote both documents, so both say the same moment
        reports.getValue(SyftReportType.CYCLONEDX).reportCreated.truncatedTo(ChronoUnit.SECONDS) shouldBe
            reports.getValue(SyftReportType.SPDX).reportCreated.truncatedTo(ChronoUnit.SECONDS)
    }

    /** A server type request the way `mise dev:seed` creates them. */
    protected fun serverType(
        name: String,
        provider: String,
        cpus: Int,
        memory: Int,
        diskSize: Int,
        diskType: String,
    ): Map<String, Any> =
        mapOf("name" to name, "provider" to provider, "cpus" to cpus, "memory" to memory, "diskSize" to diskSize, "diskType" to diskType)
}
