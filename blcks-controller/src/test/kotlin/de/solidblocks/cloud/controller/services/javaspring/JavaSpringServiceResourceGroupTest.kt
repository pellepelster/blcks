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

/**
 * What a deployment of a java-spring service provisions: the roles, applied over a lookup of the
 * machine. The machine is the server's own resource group, covered by
 * [ServerServiceResourceGroupTest][de.solidblocks.cloud.backend.server.ServerServiceResourceGroupTest].
 * The fixture's server type sits on libvirt, so that is the lookup that comes out.
 */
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
        /** Stores an executable jar the way the upload endpoint does: read on the way in. */
        private fun storeInspected(fixture: ServiceFixture) =
            artifactService.store(
                ArtifactType.JavaSpringJar,
                fixture.service.id,
                "app.jar",
                "application/java-archive",
                adminPermissions(),
                inspect = { javaSpringService.inspectArtifact(ArtifactType.JavaSpringJar, "app.jar", it) },
            ) { ByteArrayInputStream(executableJarBytes()) }

        /** Stores the same jar the way an upload from before inspections did: the row says nothing about it. */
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

        /** The blob's address, as `ArtifactService` derives it; spelled out here so the test can take it away. */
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

        /**
         * The group is built on every diff and apply tick, so what the archive is has to come off
         * the row, not out of the blob store. The blob is taken away before the build, which then
         * cannot have read it; the bytes themselves are only opened when the role is applied.
         */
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

        /**
         * A generation stored before uploads were inspected: the first build reads the bytes once
         * and records what they are, and every build after that comes off the row.
         */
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

        /** What the block sees when it resolves the machine it applies to. */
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

            // the machine belongs to the server's own group; the deployment only references it
            val roles = group.resources.single().shouldBeInstanceOf<AnsibleRoles>()
            val applied = roles.roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
            // base packages belong to the server's group: a deployment does not upgrade the server
            applied.filterIsInstance<CommonRole>().shouldBeEmpty()
            // the roots are prepared before the roles that write below them; the device comes off
            // the machine the block resolves
            val storage = applied.filterIsInstance<StorageRole>().single()
            storage.volumeDevice shouldBe "/dev/vdb"
            // every path below is derived under these roots, so storage cannot be rooted elsewhere
            storage.volumeDir shouldBe ModelConstants.storageRoot(StorageType.VOLUME)
            storage.localDir shouldBe ModelConstants.storageRoot(StorageType.LOCAL)
            applied.indexOf(storage) shouldBeLessThan applied.indexOfFirst { it is VectorServiceRole }
            // looked up by the name the provider knows it under, which is made of resource ids
            roles.server
                .shouldBeInstanceOf<LibvirtVmLookup>()
                .name shouldBe ModelConstants.serverResourceName(fixture.server)
            // resolved when the roles run, not read while the group is built
            roles.sshPrivateKey.type shouldBe SecretType.ServerSshPrivateKey
            roles.sshPrivateKey.scope shouldBe fixture.server.id
        }

        /**
         * What the diff compares: the markers an apply wrote against the ones the roles would come
         * to now. The group is built afresh for each, so anything new on every build - a logs
         * token minted per call - would apply the roles again on every diff.
         */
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

            // told whether or not an application was selected: the shipper is applied either way,
            // and one reading json as text is worse than one reading text
            vector.structuredLogging shouldBe true
        }

        /** The variables the tenant declared reach the unit's environment file, as they were stored. */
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

        /**
         * One switch, two roles: the application installs the exporter, and the shipper is told
         * where to read it. Neither is any use without the other.
         */
        @Test
        fun `the metrics switch installs the exporter and points the shipper at it`(modelTestbed: ModelTestbed) {
            val roles = rolesFor(modelTestbed, JavaSpringServiceConfig.JMX_EXPORTER)

            val java = roles.filterIsInstance<JavaServiceRole>().single()
            java.metricsPort shouldBe JavaServiceRole.DEFAULT_METRICS_PORT

            val vector = roles.filterIsInstance<VectorServiceRole>().single()
            // the loopback: the shipper reads it from the machine it runs on
            vector.scrapeEndpoints shouldBe listOf("http://localhost:${JavaServiceRole.DEFAULT_METRICS_PORT}/metrics")
        }

        /** Nothing selected does nothing: no agent on the machine, and the shipper scrapes none. */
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

        /**
         * The charts of the java virtual machine, and who gets them. They are only worth showing
         * where something fills them, so they follow the exporter rather than the type.
         */
        @Test
        fun `the machine charts appear only for a deployment that exports them`() {
            // asked about no deployment at all, and asked about one that exports nothing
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
            // a reading of the machine is a level over time, so each is a line
            charts.map { it.style }.toSet() shouldBe setOf(MetricChartStyle.line)

            val context = MetricsQueryContext(ServerResourceId("srv000000001"), "{}", "120s")
            charts.flatMap { it.lines(context) }.map { it.query }.forEach { query ->
                query shouldContain """server_resource_id="srv000000001""""
                // a server holds one reading per deployment it has run, so every query averages
                // the duplicates away rather than adding them up
                query shouldContain "avg"
                query shouldNotContain "deployment_resource_id"
            }
        }

        /** A service set to the exporter, deployed, and resolved into the roles it produces. */
        private fun rolesFor(
            modelTestbed: ModelTestbed,
            metrics: String,
        ): List<TypedRole> {
            val fixture = modelTestbed.serviceFixture()
            // the application role is only built for a service that has an application to run,
            // and it is the role that installs the exporter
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

        /**
         * The name a service answers under, and what publishes it. Hetzner serves the dns of the
         * root domain's zone, so a deployment there publishes a record beside its roles. The roles
         * wait for it, because a certificate is issued against that name.
         */
        @Test
        fun `a deployment at a provider with dns is published under its own name`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(providerType = "hetzner-cloud")
            val deployment = deployment(modelTestbed, fixture, httpPort = 8080)

            val group = javaSpringService.createResourceGroup(deployment)

            val record = group.resources.filterIsInstance<HetznerDnsRecord>().single()
            // relative to the zone that holds it, from names: a person reads and types this
            record.name shouldBe
                "${fixture.service.name.name}.${fixture.environment.name.name}.${fixture.tenant.name.name}"
            record.zone.name shouldBe baseConfiguration.rootDomain

            // caddy answers the acme challenge on 80 and serves on 443; the application's own
            // port stays closed, caddy reaches it on the machine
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
            // the name as a client dials it, and the port the tenant made public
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

            // a libvirt domain has no public address, so there is nothing a name could point at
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

        /**
         * Only an http port can be served by a web server, so an application that declares none is
         * left as it is: no record, and no site on the server.
         */
        @Test
        fun `an application with no http port is published under no name`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(providerType = "hetzner-cloud")
            val deployment = deployment(modelTestbed, fixture, httpPort = null)

            val group = javaSpringService.createResourceGroup(deployment)

            // nothing public, so nothing beside the platform's ssh is let in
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

        /**
         * The tenant says which port is served, not the row order: the web server gets the public
         * one even when another http port is listed first.
         */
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

        /**
         * A service nobody made public is served by nothing: no record is published, and the role
         * is given no domain, which also removes a site the server still carries.
         */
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

        /**
         * A name may hold more than a dns label may, so a service can carry a name that is not a
         * domain. It is then deployed without one rather than not deployed.
         */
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
            // a server of its own: the fixture's is pinned to the fixture's pair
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

            // no name, so no caddy in front: the service is reached at the machine's address and
            // its own port, and that port is what the firewall lets in
            group.resources.filterIsInstance<HetznerDnsRecord>().shouldBeEmpty()
            group.resources
                .filterIsInstance<HetznerFirewall>()
                .single()
                .rules
                .map { it.port } shouldContainExactly listOf("8080")
            group.resources.filterIsInstance<AnsibleRoles>().shouldHaveSize(1)
        }

        /**
         * A deployment of [fixture] that runs the example jar on [httpPort], public unless [public]
         * says otherwise. A null [httpPort] declares a tcp port, which no web server can serve.
         */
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

        /**
         * A linked postgres instance, deployed beside the application: the application's role is
         * handed the ticked groups as its environment, named after the instance, from the pinned
         * version.
         */
        @Test
        fun `a link to a deployed postgres instance reaches the application as its environment`(modelTestbed: ModelTestbed) {
            // each runs on a server of its own, so the fixture's pair is pinned below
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
            // the linked instance's own pair: it holds the password and pins the server the link
            // resolves to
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
                            // beside the link: both sets end up in the one environment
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
            // the application's own server; the instance sits on the fixture's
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

            // the unit, the account and the /opt directory are named after this and share one
            // namespace per server, so the environment qualifies the service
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

            // shipped before an application is selected, so the shipper is there when it arrives
            val vector =
                roles
                    .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                    .filterIsInstance<VectorServiceRole>()
                    .single()
            // named after the service's resource id qualified by the environment's, so two
            // services on one server cannot claim the same unit, account or /opt directory. Two
            // segments of 12 and a separator, because linux caps an account name at 32 characters.
            vector.units shouldBe listOf("${ModelConstants.serviceResourceName(deployment)}.service")
            vector.units.single().removeSuffix(".service") shouldBe
                "${fixture.environment.resourceId}-${fixture.service.resourceId}"
            vector.tenantResourceId shouldBe fixture.tenant.resourceId
            vector.environmentResourceId shouldBe fixture.environment.resourceId
            vector.serviceResourceId shouldBe fixture.service.resourceId
            vector.deploymentResourceId shouldBe deployment.resourceId
            vector.serverResourceId shouldBe fixture.server.resourceId
            // where the store is from the server, which is not where this controller reads
            vector.victoriaLogsUrl shouldBe victoriaLogsProperties.effectiveIngestUrl

            // the server's own secret: signed by the controller, for this server, and for the
            // tenant and environment of the deployment
            logsTokenMinter.verifies(vector.victoriaLogsToken) shouldBe true
            val claims = SignedJWT.parse(vector.victoriaLogsToken).jwtClaimsSet
            claims.subject shouldBe fixture.server.resourceId.id
            claims.getJSONObjectClaim("vm_access")["logs_account_id"] shouldBe fixture.tenant.logsAccountId.value
            claims.getJSONObjectClaim("vm_access")["logs_project_id"] shouldBe fixture.environment.logsProjectId.value
        }
    }
