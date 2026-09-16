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
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContainAnyOf
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.comparables.shouldBeLessThan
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
import java.time.Duration
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds
import java.util.UUID
import ch.qos.logback.classic.Logger as LogbackLogger

/**
 * Everything a service type's deployment path needs that is not about the type: registering a
 * tenant, seeding a provider and its server types the way `mise dev:seed` does, deploying onto a
 * real machine, and destroying that machine afterwards. What each type uploads and asserts
 * belongs to the subclass.
 *
 * Every call goes through the real security chain: the admin token for admin calls, a signed
 * bearer token from a local jwk set for tenant calls (see [IntegrationAuth]). No keycloak is
 * involved, and token validation is not relaxed.
 *
 * The concrete test carries the spring test annotations and claims its own port, because two
 * tests in one jvm are two contexts.
 */
abstract class ServiceDeploymentIntegrationTestBase(
    private val port: Int,
    private val tenantService: TenantService,
    private val deploymentService: DeploymentService,
    private val serverService: ServerService,
    private val entityHealthService: EntityHealthService,
    private val ansibleEventsRepository: AnsibleEventsRepository,
    // the stand-in from BackendServiceTestConfiguration: registering only needs a subject and a
    // group id back
    private val keycloakManager: KeycloakManager,
) {
    companion object {
        /** Statuses a deployment reads while its apply has not finished yet. */
        private val UNSETTLED = DeploymentStatus.IN_PROGRESS + DeploymentStatus.unknown

        @JvmStatic
        @DynamicPropertySource
        fun security(registry: DynamicPropertyRegistry) {
            // the only stand-in for keycloak: where the decoder fetches its keys
            registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { IntegrationAuth.jwkSetUri() }
            registry.add("solidblocks.admin.token") { IntegrationAuth.ADMIN_TOKEN }
        }

        /**
         * Where the api answers, for the port a subclass claimed. The callback plugin runs on the
         * control node beside the test, not on the provisioned machine, so localhost is right.
         *
         * A test whose machine has to reach the api itself needs a bridge address instead (see
         * `LibVirtStack.properties`).
         */
        fun baseAddress(port: Int) = "localhost:$port"

        /** Issuer and audience the real decoder enforces, from the same properties it reads. */
        private const val ISSUER = "http://localhost:8081/realms/blcks"

        private const val CLIENT_ID = "blcks-frontend"

        /** The CLI's own keycloak client, which the api accepts beside the console's. */
        const val CLI_CLIENT_ID = "blcks-cli"
    }

    /** The name of the server type the deployment lands on, seeded by [seedServerTypes]. */
    protected abstract val serverTypeName: String

    /**
     * How long [deploy] gives a rollout to settle. A rollout moves from one phase to the next on
     * the tick of a diff job, so a provider whose test slows those jobs down - to stay inside what
     * its api answers in an hour, say - waits out several of its own intervals on top of the work
     * itself, and raises this.
     */
    protected open val rolloutTimeout: Duration = ofMinutes(15)

    /** Registers the provider through the admin api, the way `mise dev:seed` does. */
    protected abstract fun seedProvider(admin: ApiClient)

    /** Registers the provider's server types, [serverTypeName] among them. */
    protected abstract fun seedServerTypes(admin: ApiClient)

    /** Whether the machine [name] exists at the provider. */
    protected abstract fun machineExists(name: String): Boolean

    /** Removes the machine called [name] and whatever was created beside it. */
    protected abstract fun destroyMachine(name: String)

    /**
     * Removes what a deployment left at the provider besides its machine, a published name for
     * example. Called for every deployment the test made, so a provider without any can skip it.
     */
    protected open fun destroyDeploymentResources(deployment: DeploymentEntity) {
    }

    /**
     * Set as soon as a name is known, so cleanup runs even if the wait times out. A set, because a
     * test that links two services deploys two machines.
     */
    private val createdServers = linkedSetOf<String>()

    /** The deployments the test made, tracked like the machines and for the same reason. */
    private val createdDeployments = mutableListOf<DeploymentEntity>()

    /** Every line the ansible provisioner logged, the playbook's own output included. */
    private val ansibleLog = ListAppender<ILoggingEvent>()

    private fun baseUrl() = "http://localhost:$port"

    protected fun adminApi() = ApiClient(baseUrl(), "Admin ${IntegrationAuth.ADMIN_TOKEN}")

    /**
     * The converter resolves the user by the token's subject and checks it against the tenant the
     * groups name, so the token carries the sub the tenant was registered with.
     *
     * Signed per request, not once for the client: a deploy polls for as long as a machine takes
     * to come up, and a token minted up front would expire half way through.
     */
    protected fun tenantApi(registered: RegisteredTenant): ApiClient = ApiClient(baseUrl()) { "Bearer ${tenantToken(registered)}" }

    /**
     * A token that resolves to [registered], the way [tenantApi] mints one for each of its
     * requests.
     *
     * [clientId] is the client the token names in `azp`. The api accepts the console's and the
     * CLI's, so a test driving the CLI mints with [CLI_CLIENT_ID] and covers what a signed-in CLI
     * actually carries.
     */
    protected fun tenantToken(
        registered: RegisteredTenant,
        clientId: String = CLIENT_ID,
    ): String = IntegrationAuth.tenantToken(registered.subject, registered.tenant.name.name, ISSUER, clientId)

    protected data class RegisteredTenant(
        val tenant: TenantEntity,
        val subject: String,
    )

    /** A service deployed onto a machine that came up, as the api and the model see it. */
    protected data class Deployed(
        /** The deployment response, for a caller asserting on what the api reported. */
        val response: JsonNode,
        val deployment: DeploymentEntity,
        val server: BaseServerEntity,
    )

    /**
     * Registers through the admin API, the same call `blcks tenant register` makes. Keycloak is
     * mocked, so this covers the user, the tenant, its default resource group and environment.
     */
    protected fun registerTenant(): RegisteredTenant {
        val subject = keycloakManager.stubRegistration()

        val name = randomName("tenant")
        adminApi()
            .post(
                "/api/v1/admin/register",
                mapOf("name" to name, "email" to "$name@blcks.local", "password" to "password1-local"),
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
     * The environment the tenant was registered with, where every deployment lands unless a test
     * names another. Read by the flag, so a test that added an environment still gets it.
     */
    protected fun defaultEnvironment(api: ApiClient): JsonNode = environments(api).single { it["publicDefault"].asBoolean() }

    /**
     * Adds an environment to the tenant through the api, the way the console does. Only the name
     * is chosen; the controller creates the keys, certificate authorities, bucket and jobs.
     */
    protected fun createEnvironment(
        api: ApiClient,
        name: String,
    ): JsonNode = api.post("/api/v1/environments", mapOf("name" to name)).successful().json()

    /**
     * Deploys [service] into [environment] onto a server of [serverTypeName], and returns once the
     * machine is up, the roles have run and the controller can reach it. After the post, the jobs
     * take over: the diff finds the machine missing and the apply creates and boots it.
     *
     * [environment] defaults to the tenant's default one.
     */
    protected fun deploy(
        api: ApiClient,
        tenant: TenantEntity,
        service: JsonNode,
        environment: JsonNode = defaultEnvironment(api),
    ): Deployed {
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
                        "service" to service["id"].asText(),
                        "environment" to environment["id"].asText(),
                        "version" to null,
                        "serverType" to serverType["id"].asText(),
                    ),
                ).successful()
                .json()

        return awaitDeployed(api, tenant, service, environment, deployment)
    }

    /**
     * Waits out the rollout [deployment] asked for, and asserts what it has to hold on the way.
     * The half of [deploy] that is not the post, so a test that asked for the rollout another way
     * - through the CLI, say - waits and asserts exactly as [deploy] does.
     *
     * [deployment] is the deployment as the API answered it, which is what `--format json` hands
     * a caller too.
     */
    protected fun awaitDeployed(
        api: ApiClient,
        tenant: TenantEntity,
        service: JsonNode,
        environment: JsonNode,
        deployment: JsonNode,
    ): Deployed {
        val serviceId = service["id"].asText()

        deployment["service"]["id"].asText() shouldBe serviceId
        deployment["environment"]["id"].asText() shouldBe environment["id"].asText()

        // the deployment owns its server, named after its pair
        val server = deployment["server"].shouldNotBeNull()
        server["name"].asText() shouldBe
            serverName(
                TenantName(tenant.name.name),
                EnvironmentName(environment["name"].asText()),
                ServiceName(service["name"].asText()),
            )

        // What the machine is called at its provider; the api reports the display name instead.
        // Registered for cleanup before the wait, because a failure below can leave a machine.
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

        // An existing machine is not a provisioned service, and neither is the first recap: the
        // server's apply upgrades the system first, and the deployment's apply follows. The
        // deployment's status tells the two runs apart.
        val settled =
            await
                .atMost(rolloutTimeout)
                .pollInterval(ofSeconds(10))
                .until({ deploymentStatus(api, deployment) }, { it !in UNSETTLED })

        settled shouldBe DeploymentStatus.idle

        // ansible's own recap: the primary evidence that the roles ran
        val recap = ansibleRecap(machineName).shouldNotBeNull()
        recap shouldContain "unreachable=0"
        recap shouldContain "failed=0"

        // the apply wrote the address back to the server entity, where readers find it
        val provisioned =
            serverService
                .get(ServerId(UUID.fromString(server["id"].asText())), adminPermissions())
                .shouldNotBeNull()
                .server
        provisioned.ipAddressV4.shouldNotBeNull()

        // and with the address known the health check reaches the machine, with the per-server
        // key and the provider's login
        await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
            entityHealthService.latest(provisioned.id)?.status == HealthStatus.healthy
        }

        // the machine reported back over the api: the callback authenticated as the server, the
        // metadata named this deployment, and one run holds one run id
        val recorded = ansibleEventsRepository.list(DeploymentResourceId(deployment["resourceId"].asText()))
        recorded.shouldNotBeEmpty()
        recorded.map { it.provisionerRunResourceId }.toSet() shouldHaveSize 1
        // stored as it arrived, not as parsed
        recorded.map { it.event }.any { it.contains("play_start") } shouldBe true

        return Deployed(deployment, deploymentEntity, provisioned)
    }

    /**
     * Asks for the deployment to be deleted, the way the console's Delete does, and waits for
     * `deleted` on the row, which the destroy job sets once every resource it could take down is
     * gone. The machine goes with it, so this waits for the machine to be destroyed as well.
     * Returns the deployment row as it is then.
     *
     * What the machine no longer answers with is the caller's to assert, and so is the activity
     * log.
     */
    protected fun deleteDeployment(
        api: ApiClient,
        deployed: Deployed,
    ): JsonNode {
        val id = deployed.response["id"].asText()

        val requested = api.delete("/api/v1/deployments/$id").successful().json()
        requested.hasNonNull("deletionRequested") shouldBe true
        requested.hasNonNull("deleted") shouldBe false

        // the destroy job runs on the diff interval and takes as long as removing the roles - a
        // postgres instance takes a last full backup first
        val deleted =
            await
                .atMost(ofMinutes(10))
                .pollInterval(ofSeconds(5))
                .until({ api.get("/api/v1/deployments/$id").successful().json() }, { it.hasNonNull("deleted") })

        // and the machine the deployment brought: the delete of the deployment asks for it, and
        // the server's own destroy job takes it down
        val server = deployed.server.id.uuid
        await
            .atMost(ofMinutes(5))
            .pollInterval(ofSeconds(5))
            .until({ api.get("/api/v1/servers/$server").successful().json() }, { it.hasNonNull("deleted") })

        return deleted
    }

    /**
     * Waits for the deployment's health check to report healthy, which covers the whole chain: the
     * type declares a check, the parent gate and the rollout gate let it run, the context opened an
     * ssh session, and the probe reached the service through a forwarded port.
     *
     * Not immediate after the service answers: the check starts when the first rollout is complete
     * and runs on its own interval after that.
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
     * The playbook's summary line for [server], from what the provisioner logged. The roles leave
     * nothing queryable behind, so the recap is the evidence. Null until a run finishes.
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
     * The apply creates a real machine, so it is removed even when the test failed early. Nothing
     * else cleans it up, and one left behind keeps billing.
     */
    @AfterEach
    fun destroyCreatedServers() {
        val names = createdServers.toList()
        createdServers.clear()
        val deployments = createdDeployments.toList()
        createdDeployments.clear()

        // one deployment's resources failing to go must not leave the machines of the others
        deployments.forEach { runCatching { destroyDeploymentResources(it) } }

        names.forEach { name ->
            if (machineExists(name)) {
                destroyMachine(name)
            }
        }
    }

    /**
     * Makes the machine report the SBOM of what it has installed, and waits for both formats.
     *
     * The report follows the update, so this runs the unattended-upgrades unit and lets its
     * `OnSuccess` start it - the path a machine takes on its own. Nothing is stubbed: the machine
     * posts over the bridge with the api secret of its server.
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

        // syft posts twice within seconds, but the unit runs only after the upgrade returns
        await atMost ofMinutes(5) withPollInterval ofSeconds(5) until {
            serverSyftReportsRepository.list(server.id).map { it.type }.toSet() ==
                setOf(SyftReportType.CYCLONEDX, SyftReportType.SPDX)
        }

        val reports = serverSyftReportsRepository.list(server.id).associateBy { it.type }

        // each row parses as the format it is filed under, so what was stored is a real SBOM
        val cycloneDx =
            SbomParser.parse(reports.getValue(SyftReportType.CYCLONEDX).report).shouldBeInstanceOf<Sbom.CycloneDx>()
        cycloneDx.bom.allComponents.map { it.name } shouldContainAnyOf listOf("bash", "dpkg")

        val spdx = SbomParser.parse(reports.getValue(SyftReportType.SPDX).report).shouldBeInstanceOf<Sbom.Spdx>()
        spdx.document.packages.map { it.name } shouldContainAnyOf listOf("bash", "dpkg")

        // timed by the scan, not by the write: a row says what its own document says, give or take
        // the microseconds postgres keeps of the nanoseconds the document carries. A row timed by
        // the write instead would sit a whole scan of the disk behind its document.
        //
        // Compared by distance rather than by truncating both to the second: truncation splits two
        // neighbouring moments whenever they straddle a second boundary, which makes the assertion
        // fail on the clock rather than on the behaviour.
        reports.values.forEach {
            val scanned = SbomParser.parse(it.report).timestamp.shouldNotBeNull()
            withClue(it.type) { Duration.between(it.reportCreated, scanned).abs() shouldBeLessThan ofSeconds(1) }
        }

        // one scan wrote both documents, so both say nearly the same moment: syft encodes its
        // outputs one after the other, and SPDX carries whole seconds where CycloneDX carries
        // fractions, so the two stamps differ by a fraction of a second. Two scans of their own
        // would sit a whole scan apart.
        withClue("the two formats of one scan") {
            Duration
                .between(
                    reports.getValue(SyftReportType.CYCLONEDX).reportCreated,
                    reports.getValue(SyftReportType.SPDX).reportCreated,
                ).abs() shouldBeLessThan ofSeconds(5)
        }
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
