package de.solidblocks.cloud.controller.services.javaspring

import com.nimbusds.jwt.SignedJWT
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.JavaServiceRole
import de.solidblocks.cloud.ansible.roles.RoleMarkers
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.TypedRole
import de.solidblocks.cloud.ansible.roles.VectorServiceRole
import de.solidblocks.cloud.api.TestRuntimeContext
import de.solidblocks.cloud.api.resources.ResourceLabelKeys
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.executableJarBytes
import de.solidblocks.cloud.controller.service.model.MetricChartStyle
import de.solidblocks.cloud.controller.service.model.MetricsQueryContext
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfigurationOption
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringPort
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.artifacts.ArtifactEntity
import de.solidblocks.cloud.model.artifacts.ArtifactFormat
import de.solidblocks.cloud.model.artifacts.ArtifactInspection
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbed.ServiceFixture
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.artifact.ArtifactService
import de.solidblocks.core.secret.SecretService
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.provisioner.hetzner.cloud.dnsrecord.HetznerDnsRecord
import de.solidblocks.provisioner.hetzner.cloud.firewall.HetznerFirewall
import de.solidblocks.provisioner.libvirt.LibvirtVmLookup
import de.solidblocks.storage.BinaryStorage
import de.solidblocks.storage.BlobPath
import de.solidblocks.victorialogs.LogsTokenMinter
import de.solidblocks.victorialogs.VictoriaLogsProperties
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.io.ByteArrayInputStream

@BackendServiceTest
@DisableJobs
class JavaSpringServiceResourceGroupTest
    @Autowired
    constructor(
        private val javaSpringService: JavaSpringService,
        private val artifactService: ArtifactService,
        private val secretService: SecretService,
        private val victoriaLogsProperties: VictoriaLogsProperties,
        private val logsTokenMinter: LogsTokenMinter,
        private val baseConfiguration: SolidblocksBaseConfiguration,
        private val binaryStorage: BinaryStorage,
    ) {
        private fun storeInspected(fixture: ServiceFixture) =
            artifactService.store(
                ArtifactType.JavaSpringJar,
                fixture.service.id,
                "app.jar",
                "application/java-archive",
                adminPermissions(),
                inspect = { javaSpringService.inspectArtifact(ArtifactType.JavaSpringJar, "app.jar", it) },
            ) { ByteArrayInputStream(executableJarBytes()) }

        private fun storeUninspected(fixture: ServiceFixture) =
            artifactService.store(
                ArtifactType.JavaSpringJar,
                fixture.service.id,
                "app.jar",
                "application/java-archive",
                adminPermissions(),
            ) { ByteArrayInputStream(executableJarBytes()) }

        private fun deploymentOf(
            modelTestbed: ModelTestbed,
            fixture: ServiceFixture,
            artifact: ArtifactEntity,
        ): DeploymentEntity {
            val version =
                modelTestbed.servicesRepository
                    .update(
                        fixture.service.id,
                        mapOf(JavaSpringServiceConfig.ARTIFACT to artifact.id.uuid.toString()),
                        adminPermissions(),
                    )!!
                    .configurationVersion!!
            return modelTestbed.deploymentsRepository.create(
                fixture.service.id,
                fixture.environment.id,
                adminPermissions(),
                version = version,
            )
        }

        private fun blobPath(
            fixture: ServiceFixture,
            artifact: ArtifactEntity,
        ) = BlobPath(
            fixture.tenant.resourceId,
            listOf(fixture.service.resourceId),
            listOf(
                StorageConstants.ARTIFACTS_DIRECTORY,
                ArtifactType.JavaSpringJar.artifactName,
                artifact.generation.toString(),
                artifact.filename,
            ),
        )

        private fun javaRole(deployment: DeploymentEntity) =
            javaSpringService
                .createResourceGroup(deployment)
                .resources
                .single()
                .shouldBeInstanceOf<AnsibleRoles>()
                .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                .filterIsInstance<JavaServiceRole>()
                .single()

        @Test
        fun `the group is built without opening the archive`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifact = storeInspected(fixture)
            artifact.inspection shouldBe ArtifactInspection(ArtifactFormat.JAR, "com.example.Application")
            val deployment = deploymentOf(modelTestbed, fixture, artifact)

            binaryStorage.delete(blobPath(fixture, artifact))
            artifactService.open(artifact).shouldBeNull()

            val java = javaRole(deployment)
            java.jar.shouldNotBeNull().filename shouldBe "app.jar"
            java.zip.shouldBeNull()
        }

        @Test
        fun `an uninspected generation is read once and then comes off the row`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifact = storeUninspected(fixture)
            artifact.inspection.shouldBeNull()
            val deployment = deploymentOf(modelTestbed, fixture, artifact)

            javaRole(deployment).jar.shouldNotBeNull()
            artifactService.get(artifact.id, adminPermissions())!!.inspection shouldBe
                ArtifactInspection(ArtifactFormat.JAR, "com.example.Application")

            binaryStorage.delete(blobPath(fixture, artifact))
            javaRole(deployment).jar.shouldNotBeNull()
        }

        private fun machineRuntime(device: String?) =
            object : ServerResourceRuntime {
                override val ipAddress = "10.0.0.1"
                override val sshUser = "debian"
                override val dataVolumeDevice = device
            }

        @Test
        fun `a deployment without a server provisions nothing`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val deployment =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            javaSpringService.createResourceGroup(deployment).resources.shouldBeEmpty()
        }

        @Test
        fun `a deployment on a server applies the common role over a lookup of its machine`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            val group = javaSpringService.createResourceGroup(deployment)

            val roles = group.resources.single().shouldBeInstanceOf<AnsibleRoles>()
            val applied = roles.roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
            applied.filterIsInstance<CommonRole>().shouldBeEmpty()
            val storage = applied.filterIsInstance<StorageRole>().single()
            storage.volumeDevice shouldBe "/dev/vdb"
            storage.volumeDir shouldBe ModelConstants.storageRoot(StorageType.VOLUME)
            storage.localDir shouldBe ModelConstants.storageRoot(StorageType.LOCAL)
            applied.indexOf(storage) shouldBeLessThan applied.indexOfFirst { it is VectorServiceRole }
            roles.server
                .shouldBeInstanceOf<LibvirtVmLookup>()
                .name shouldBe ModelConstants.serverResourceName(fixture.server)
            roles.sshPrivateKey.type shouldBe SecretType.ServerSshPrivateKey
            roles.sshPrivateKey.scope shouldBe fixture.server.id
        }

        @Test
        fun `the roles fingerprint the same however often the group is built`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            fun markers() =
                RoleMarkers.of(
                    javaSpringService
                        .createResourceGroup(deployment)
                        .resources
                        .single()
                        .shouldBeInstanceOf<AnsibleRoles>()
                        .roles(TestRuntimeContext(machineRuntime("/dev/vdb"))),
                )

            markers() shouldBe markers()
        }

        @Test
        fun `a machine reporting no volume fails the roles rather than storing on its local disk`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            val roles =
                javaSpringService
                    .createResourceGroup(deployment)
                    .resources
                    .single()
                    .shouldBeInstanceOf<AnsibleRoles>()

            shouldThrow<RuntimeException> {
                roles.roles(TestRuntimeContext(machineRuntime(null)))
            }.message shouldContain "has no storage volume to mount"
        }

        @Test
        fun `the logging switch reaches the shipper, which has to read what the application writes`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val version =
                modelTestbed.servicesRepository
                    .update(
                        fixture.service.id,
                        mapOf(JavaSpringServiceConfig.STRUCTURED_LOGGING to true),
                        adminPermissions(),
                    )!!
                    .configurationVersion!!

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = version,
                )

            val vector =
                javaSpringService
                    .createResourceGroup(deployment)
                    .resources
                    .single()
                    .shouldBeInstanceOf<AnsibleRoles>()
                    .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                    .filterIsInstance<VectorServiceRole>()
                    .single()

            vector.structuredLogging shouldBe true
        }

        @Test
        fun `the declared environment variables reach the application`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifact =
                artifactService.store(
                    ArtifactType.JavaSpringJar,
                    fixture.service.id,
                    "app.jar",
                    "application/java-archive",
                    adminPermissions(),
                ) {
                    ByteArrayInputStream(executableJarBytes())
                }
            val version =
                modelTestbed.servicesRepository
                    .update(
                        fixture.service.id,
                        mapOf(
                            JavaSpringServiceConfig.ARTIFACT to artifact.id.uuid.toString(),
                            JavaSpringServiceConfig.ENVIRONMENT to mapOf("SPRING_PROFILES_ACTIVE" to "prod", "JAVA_OPTS" to "-Xmx512m"),
                        ),
                        adminPermissions(),
                    )!!
                    .configurationVersion!!
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = version,
                )

            val java =
                javaSpringService
                    .createResourceGroup(deployment)
                    .resources
                    .single()
                    .shouldBeInstanceOf<AnsibleRoles>()
                    .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                    .filterIsInstance<JavaServiceRole>()
                    .single()

            java.environment shouldBe mapOf("SPRING_PROFILES_ACTIVE" to "prod", "JAVA_OPTS" to "-Xmx512m")
        }

        @Test
        fun `the metrics switch installs the exporter and points the shipper at it`(modelTestbed: ModelTestbed) {
            val roles = rolesFor(modelTestbed, JavaSpringServiceConfig.JMX_EXPORTER)

            val java = roles.filterIsInstance<JavaServiceRole>().single()
            java.metricsPort shouldBe JavaServiceRole.DEFAULT_METRICS_PORT

            val vector = roles.filterIsInstance<VectorServiceRole>().single()
            vector.scrapeEndpoints shouldBe listOf("http://localhost:${JavaServiceRole.DEFAULT_METRICS_PORT}/metrics")
        }

        @Test
        fun `nothing selected installs no exporter and scrapes nothing`(modelTestbed: ModelTestbed) {
            val roles = rolesFor(modelTestbed, "")

            roles
                .filterIsInstance<JavaServiceRole>()
                .single()
                .metricsPort
                .shouldBeNull()
            roles.filterIsInstance<VectorServiceRole>().single().scrapeEndpoints shouldBe emptyList()
        }

        @Test
        fun `the machine charts appear only for a deployment that exports them`() {
            javaSpringService.metricCharts(null).shouldBeEmpty()
            javaSpringService.metricCharts(mapOf(JavaSpringServiceConfig.METRICS to "")).shouldBeEmpty()

            val charts =
                javaSpringService.metricCharts(mapOf(JavaSpringServiceConfig.METRICS to JavaSpringServiceConfig.JMX_EXPORTER))

            charts.map { it.id } shouldBe
                listOf(
                    JavaSpringService.HEAP_CHART,
                    JavaSpringService.NON_HEAP_CHART,
                    JavaSpringService.GC_CHART,
                    JavaSpringService.THREADS_CHART,
                    JavaSpringService.CLASSES_CHART,
                )
            charts.map { it.style }.toSet() shouldBe setOf(MetricChartStyle.line)

            val context = MetricsQueryContext(ServerResourceId("srv000000001"), "{}", "120s")
            charts.flatMap { it.lines(context) }.map { it.query }.forEach { query ->
                query shouldContain """server_resource_id="srv000000001""""
                query shouldContain "avg"
                query shouldNotContain "deployment_resource_id"
            }
        }

        private fun rolesFor(
            modelTestbed: ModelTestbed,
            metrics: String,
        ): List<TypedRole> {
            val fixture = modelTestbed.serviceFixture()
            val artifact =
                artifactService.store(
                    ArtifactType.JavaSpringJar,
                    fixture.service.id,
                    "app.jar",
                    "application/java-archive",
                    adminPermissions(),
                ) {
                    ByteArrayInputStream(executableJarBytes())
                }
            val version =
                modelTestbed.servicesRepository
                    .update(
                        fixture.service.id,
                        mapOf(
                            JavaSpringServiceConfig.ARTIFACT to artifact.id.uuid.toString(),
                            JavaSpringServiceConfig.METRICS to metrics,
                        ),
                        adminPermissions(),
                    )!!
                    .configurationVersion!!

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = version,
                )

            return javaSpringService
                .createResourceGroup(deployment)
                .resources
                .single()
                .shouldBeInstanceOf<AnsibleRoles>()
                .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
        }

        @Test
        fun `a deployment at a provider with dns is published under its own name`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(providerType = "hetzner-cloud")
            val deployment = deployment(modelTestbed, fixture, httpPort = 8080)

            val group = javaSpringService.createResourceGroup(deployment)

            val record = group.resources.filterIsInstance<HetznerDnsRecord>().single()
            record.name shouldBe
                "${fixture.service.name.name}.${fixture.environment.name.name}.${fixture.tenant.name.name}"
            record.zone.name shouldBe baseConfiguration.rootDomain

            val firewall = group.resources.filterIsInstance<HetznerFirewall>().single()
            firewall.name shouldBe ModelConstants.serviceResourceName(deployment)
            firewall.rules.map { it.port } shouldContainExactly listOf("80", "443")
            firewall.appliedToLabels shouldBe
                mapOf(
                    ResourceLabelKeys.ENVIRONMENT_RESOURCE_ID to fixture.environment.resourceId.id,
                    ResourceLabelKeys.SERVICE_RESOURCE_ID to fixture.service.resourceId.id,
                )

            val roles = group.resources.filterIsInstance<AnsibleRoles>().single()
            roles.dependsOn shouldContain record
            roles.dependsOn shouldContain firewall

            val java =
                roles
                    .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                    .filterIsInstance<JavaServiceRole>()
                    .single()
            java.domain shouldBe
                "${fixture.service.name.name}.${fixture.environment.name.name}." +
                "${fixture.tenant.name.name}.${baseConfiguration.rootDomain}"
            java.port shouldBe 8080
            java.ssl shouldBe !baseConfiguration.sslDisable
            java.acmeEmail shouldBe "info@${baseConfiguration.rootDomain}"
        }

        @Test
        fun `a deployment at a provider without dns keeps its ports and gets no name`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment = deployment(modelTestbed, fixture, httpPort = 8080)

            val group = javaSpringService.createResourceGroup(deployment)

            group.resources.single().shouldBeInstanceOf<AnsibleRoles>()
            group.resources
                .single()
                .shouldBeInstanceOf<AnsibleRoles>()
                .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                .filterIsInstance<JavaServiceRole>()
                .single()
                .domain
                .shouldBeNull()
        }

        @Test
        fun `an application with no http port is published under no name`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(providerType = "hetzner-cloud")
            val deployment = deployment(modelTestbed, fixture, httpPort = null)

            val group = javaSpringService.createResourceGroup(deployment)

            group.resources.filterIsInstance<HetznerDnsRecord>().shouldBeEmpty()
            group.resources
                .single()
                .shouldBeInstanceOf<AnsibleRoles>()
                .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                .filterIsInstance<JavaServiceRole>()
                .single()
                .domain
                .shouldBeNull()
        }

        @Test
        fun `the public port is what is served, whatever order the ports are in`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(providerType = "hetzner-cloud")
            val artifact =
                artifactService.store(
                    ArtifactType.JavaSpringJar,
                    fixture.service.id,
                    "app.jar",
                    "application/java-archive",
                    adminPermissions(),
                ) {
                    ByteArrayInputStream(executableJarBytes())
                }
            val version =
                modelTestbed.servicesRepository
                    .update(
                        fixture.service.id,
                        mapOf(
                            JavaSpringServiceConfig.ARTIFACT to artifact.id.uuid.toString(),
                            JavaSpringServiceConfig.PORTS to
                                JavaSpringServiceConfig.portAttributes(
                                    listOf(
                                        JavaSpringPort(8080, "http"),
                                        JavaSpringPort(9090, "http", public = true),
                                    ),
                                ),
                        ),
                        adminPermissions(),
                    )!!
                    .configurationVersion!!
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = version,
                )

            javaSpringService.publicPort(deployment)?.port shouldBe 9090

            javaSpringService
                .createResourceGroup(deployment)
                .resources
                .filterIsInstance<AnsibleRoles>()
                .single()
                .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                .filterIsInstance<JavaServiceRole>()
                .single()
                .port shouldBe 9090
        }

        @Test
        fun `a service with no public port publishes no name`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(providerType = "hetzner-cloud")
            val deployment = deployment(modelTestbed, fixture, httpPort = 8080, public = false)

            val group = javaSpringService.createResourceGroup(deployment)

            group.resources.filterIsInstance<HetznerDnsRecord>().shouldBeEmpty()
            group.resources
                .single()
                .shouldBeInstanceOf<AnsibleRoles>()
                .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                .filterIsInstance<JavaServiceRole>()
                .single()
                .domain
                .shouldBeNull()
        }

        @Test
        fun `a service whose name is no dns label is deployed without a name`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(providerType = "hetzner-cloud")
            val service =
                modelTestbed.servicesRepository.create(
                    fixture.resourceGroup.id,
                    "my_app.1",
                    JavaSpringService.TYPE,
                    adminPermissions(),
                )
            val server =
                modelTestbed.environmentServersRepository.create(
                    fixture.serverType.id,
                    "named-server",
                    fixture.environment.id,
                    adminPermissions(),
                )
            modelTestbed.serviceEnvironmentsRepository.create(service.id, fixture.environment.id, adminPermissions(), server.id)
            val version =
                modelTestbed.servicesRepository
                    .update(
                        service.id,
                        mapOf(
                            JavaSpringServiceConfig.PORTS to
                                JavaSpringServiceConfig.portAttributes(listOf(JavaSpringPort(8080, "http", public = true))),
                        ),
                        adminPermissions(),
                    )!!
                    .configurationVersion!!
            val deployment =
                modelTestbed.deploymentsRepository.create(service.id, fixture.environment.id, adminPermissions(), version = version)

            val group = javaSpringService.createResourceGroup(deployment)

            group.resources.filterIsInstance<HetznerDnsRecord>().shouldBeEmpty()
            group.resources
                .filterIsInstance<HetznerFirewall>()
                .single()
                .rules
                .map { it.port } shouldContainExactly listOf("8080")
            group.resources.filterIsInstance<AnsibleRoles>().shouldHaveSize(1)
        }

        private fun deployment(
            modelTestbed: ModelTestbed,
            fixture: ModelTestbed.ServiceFixture,
            httpPort: Int?,
            public: Boolean = true,
        ): DeploymentEntity {
            val artifact =
                artifactService.store(
                    ArtifactType.JavaSpringJar,
                    fixture.service.id,
                    "app.jar",
                    "application/java-archive",
                    adminPermissions(),
                ) {
                    ByteArrayInputStream(executableJarBytes())
                }
            val version =
                modelTestbed.servicesRepository
                    .update(
                        fixture.service.id,
                        mapOf(
                            JavaSpringServiceConfig.ARTIFACT to artifact.id.uuid.toString(),
                            JavaSpringServiceConfig.PORTS to
                                JavaSpringServiceConfig.portAttributes(
                                    listOf(
                                        httpPort?.let { JavaSpringPort(it, "http", public = public) }
                                            ?: JavaSpringPort(6379, "tcp"),
                                    ),
                                ),
                        ),
                        adminPermissions(),
                    )!!
                    .configurationVersion!!

            return modelTestbed.deploymentsRepository.create(
                fixture.service.id,
                fixture.environment.id,
                adminPermissions(),
                version = version,
            )
        }

        @Test
        fun `a link to a deployed postgres instance reaches the application as its environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)

            val database =
                modelTestbed.servicesRepository.create(
                    fixture.resourceGroup.id,
                    "database-1",
                    PostgresqlStandaloneService.TYPE,
                    adminPermissions(),
                    mapOf(
                        PostgresqlStandaloneServiceConfig.VERSION to "17",
                        PostgresqlStandaloneServiceConfig.DATABASES to emptyList<Any>(),
                    ),
                )
            val databaseEnvironment =
                modelTestbed.serviceEnvironmentsRepository.create(
                    database.id,
                    fixture.environment.id,
                    adminPermissions(),
                    fixture.server.id,
                )
            secretService.create(SecretType.ServicePostgresqlSuperuserPassword, databaseEnvironment.id, "super-secret")
            modelTestbed.serversRepository.updateIpAddresses(fixture.server.id, "10.0.0.5", null, adminPermissions())
            modelTestbed.deploymentsRepository.create(
                database.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
            )

            val artifact =
                artifactService.store(
                    ArtifactType.JavaSpringJar,
                    fixture.service.id,
                    "app.jar",
                    "application/java-archive",
                    adminPermissions(),
                ) {
                    ByteArrayInputStream(executableJarBytes())
                }
            val version =
                modelTestbed.servicesRepository
                    .update(
                        fixture.service.id,
                        mapOf(
                            JavaSpringServiceConfig.ARTIFACT to artifact.id.uuid.toString(),
                            JavaSpringServiceConfig.ENVIRONMENT to mapOf("SPRING_PROFILES_ACTIVE" to "prod"),
                            JavaSpringServiceConfig.LINKS to
                                listOf(
                                    mapOf(
                                        ServiceLinkConfigurationOption.SERVICE to database.id.uuid.toString(),
                                        ServiceLinkConfigurationOption.GROUPS to
                                            listOf(PostgresqlStandaloneService.CONNECTION_GROUP, PostgresqlStandaloneService.ADMIN_GROUP),
                                    ),
                                ),
                        ),
                        adminPermissions(),
                    )!!
                    .configurationVersion!!
            val server =
                modelTestbed.environmentServersRepository.create(
                    fixture.serverType.id,
                    "app-server",
                    fixture.environment.id,
                    adminPermissions(),
                )
            modelTestbed.serviceEnvironmentsRepository.addServer(fixture.serviceEnvironment.id, server.id)

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = version,
                )

            val java =
                javaSpringService
                    .createResourceGroup(deployment)
                    .resources
                    .single()
                    .shouldBeInstanceOf<AnsibleRoles>()
                    .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                    .filterIsInstance<JavaServiceRole>()
                    .single()

            java.id shouldBe "${fixture.environment.resourceId}-${fixture.service.resourceId}"
            java.id.length shouldBeLessThanOrEqual 32

            java.environment shouldBe
                mapOf(
                    "SPRING_PROFILES_ACTIVE" to "prod",
                    "BLCKS_DATABASE_1_HOST" to "10.0.0.5",
                    "BLCKS_DATABASE_1_PORT" to "5432",
                    "BLCKS_DATABASE_1_ADMIN_USER" to PostgresqlStandaloneService.SUPERUSER,
                    "BLCKS_DATABASE_1_ADMIN_PASSWORD" to "super-secret",
                )
        }

        @Test
        fun `a deployment on a server ships the application's journal labelled with its ids`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            val roles =
                javaSpringService
                    .createResourceGroup(deployment)
                    .resources
                    .single()
                    .shouldBeInstanceOf<AnsibleRoles>()

            val vector =
                roles
                    .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                    .filterIsInstance<VectorServiceRole>()
                    .single()
            vector.units shouldBe listOf("${ModelConstants.serviceResourceName(deployment)}.service")
            vector.units.single().removeSuffix(".service") shouldBe
                "${fixture.environment.resourceId}-${fixture.service.resourceId}"
            vector.tenantResourceId shouldBe fixture.tenant.resourceId
            vector.environmentResourceId shouldBe fixture.environment.resourceId
            vector.serviceResourceId shouldBe fixture.service.resourceId
            vector.deploymentResourceId shouldBe deployment.resourceId
            vector.serverResourceId shouldBe fixture.server.resourceId
            vector.victoriaLogsUrl shouldBe victoriaLogsProperties.effectiveIngestUrl

            logsTokenMinter.verifies(vector.victoriaLogsToken) shouldBe true
            val claims = SignedJWT.parse(vector.victoriaLogsToken).jwtClaimsSet
            claims.subject shouldBe fixture.server.resourceId.id
            claims.getJSONObjectClaim("vm_access")["logs_account_id"] shouldBe fixture.tenant.logsAccountId.value
            claims.getJSONObjectClaim("vm_access")["logs_project_id"] shouldBe fixture.environment.logsProjectId.value
        }
    }
