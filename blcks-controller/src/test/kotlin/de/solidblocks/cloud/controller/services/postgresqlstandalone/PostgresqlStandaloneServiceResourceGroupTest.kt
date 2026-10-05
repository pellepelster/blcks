package de.solidblocks.cloud.controller.services.postgresqlstandalone

import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import de.solidblocks.cloud.ansible.roles.RoleMarkers
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.VectorFileFormat
import de.solidblocks.cloud.ansible.roles.VectorServiceRole
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.TestRuntimeContext
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.providers.aws.SolidblocksAwsConfiguration
import de.solidblocks.cloud.controller.service.model.MetricChartStyle
import de.solidblocks.cloud.controller.service.model.MetricsQueryContext
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.seedBackupRepository
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.provisioner.aws.s3.AwsS3BucketLookup
import de.solidblocks.provisioner.aws.s3.AwsS3BucketRuntime
import de.solidblocks.provisioner.libvirt.LibvirtVmLookup
import de.solidblocks.provisioner.postgresql.database.PostgresqlDatabase
import de.solidblocks.provisioner.postgresql.grant.PostgresqlDatabaseGrant
import de.solidblocks.provisioner.postgresql.user.PostgresqlUser
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
@DisableJobs
class PostgresqlStandaloneServiceResourceGroupTest
    @Autowired
    constructor(
        private val postgresqlStandaloneService: PostgresqlStandaloneService,
        private val secretService: SecretService,
        private val awsConfiguration: SolidblocksAwsConfiguration,
    ) {
        private fun machineRuntime(device: String?) =
            object : ServerResourceRuntime {
                override val ipAddress = "10.0.0.1"
                override val sshUser = "debian"
                override val dataVolumeDevice = device
            }

        private fun rolesContext(
            bucket: String?,
            device: String? = "/dev/vdb",
        ) = TestRuntimeContext(
            machineRuntime(device),
            mapOf(AwsS3BucketLookup::class to bucket?.let { AwsS3BucketRuntime(it, awsConfiguration.region) }),
        )

        @Test
        fun `a deployment without a server provisions nothing`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val deployment =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            postgresqlStandaloneService.createResourceGroup(deployment).resources.shouldBeEmpty()
        }

        @Test
        fun `the roles fingerprint the same however often the group is built`(modelTestbed: ModelTestbed) {
            val fixture = postgresFixture(modelTestbed)
            val version =
                modelTestbed.servicesRepository
                    .update(fixture.service.id, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "17"), adminPermissions())!!
                    .configurationVersion!!
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = version,
                )

            fun markers() =
                RoleMarkers.of(
                    postgresqlStandaloneService
                        .createResourceGroup(deployment)
                        .resources
                        .filterIsInstance<AnsibleRoles>()
                        .single()
                        .roles(rolesContext(ModelConstants.environmentResourceName(fixture.environment))),
                )

            markers() shouldBe markers()
        }

        @Test
        fun `a deployment on a server installs the instance below the volume root`(modelTestbed: ModelTestbed) {
            val fixture = postgresFixture(modelTestbed)
            val version =
                modelTestbed.servicesRepository
                    .update(fixture.service.id, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "17"), adminPermissions())!!
                    .configurationVersion!!

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = version,
                )

            val roles =
                postgresqlStandaloneService
                    .createResourceGroup(deployment)
                    .resources
                    .single()
                    .shouldBeInstanceOf<AnsibleRoles>()
            val applied = roles.roles(rolesContext(ModelConstants.environmentResourceName(fixture.environment)))

            applied.filterIsInstance<CommonRole>().shouldBeEmpty()
            val storage = applied.filterIsInstance<StorageRole>().single()
            storage.volumeDevice shouldBe "/dev/vdb"
            val postgres = applied.filterIsInstance<PostgresStandaloneRole>().single()
            applied.indexOf(storage) shouldBeLessThan applied.indexOf(postgres)

            postgres.id shouldBe ModelConstants.postgresInstanceResourceName(deployment)
            postgres.id shouldBe "${fixture.environment.resourceId}_${fixture.service.resourceId}"
            postgres.baseDataDir shouldBe
                ModelConstants.deploymentDataDir(StorageType.VOLUME, deployment, StorageConstants.POSTGRESQL_DIRECTORY)
            postgres.password shouldBe "instance-secret"
            postgres.logDir shouldBe "${postgres.baseDataDir}/${postgres.id}/logs"
            postgres.port shouldBe PostgresqlStandaloneService.PORT
            postgres.version shouldBe 17

            roles.server
                .shouldBeInstanceOf<LibvirtVmLookup>()
                .name shouldBe ModelConstants.serverResourceName(fixture.server)
            roles.sshPrivateKey.type shouldBe SecretType.ServerSshPrivateKey
            roles.sshPrivateKey.scope shouldBe fixture.server.id
        }

        private fun postgresRole(
            deployment: DeploymentEntity,
            context: ProvisionerLookupContext = rolesContext(ModelConstants.environmentResourceName(deployment.environment)),
        ): PostgresStandaloneRole =
            postgresqlStandaloneService
                .createResourceGroup(deployment)
                .resources
                .single()
                .shouldBeInstanceOf<AnsibleRoles>()
                .roles(context)
                .filterIsInstance<PostgresStandaloneRole>()
                .single()

        private fun postgresFixture(modelTestbed: ModelTestbed): ModelTestbed.ServiceFixture {
            val fixture = modelTestbed.serviceFixture()
            secretService.create(SecretType.ServicePostgresqlSuperuserPassword, fixture.serviceEnvironment.id, "instance-secret")
            seedBackupRepository(secretService, fixture.environment.id)
            return fixture
        }

        private val deployConfiguration = mapOf<String, Any>(PostgresqlStandaloneServiceConfig.VERSION to "17")

        private fun deployment(
            modelTestbed: ModelTestbed,
            fixture: ModelTestbed.ServiceFixture,
        ): DeploymentEntity {
            val version =
                modelTestbed.servicesRepository
                    .update(fixture.service.id, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "17"), adminPermissions())!!
                    .configurationVersion!!

            return modelTestbed.deploymentsRepository.create(
                fixture.service.id,
                fixture.environment.id,
                adminPermissions(),
                version = version,
            )
        }

        @Test
        fun `building the roles fails when the environment lost its repository`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            secretService.create(SecretType.ServicePostgresqlSuperuserPassword, fixture.serviceEnvironment.id, "instance-secret")

            shouldThrow<IllegalStateException> {
                postgresRole(deployment(modelTestbed, fixture))
            }.message shouldContain "nowhere to back up to"
        }

        @Test
        fun `building the roles fails when the bucket is gone from the account`(modelTestbed: ModelTestbed) {
            val fixture = postgresFixture(modelTestbed)
            val deployment = deployment(modelTestbed, fixture)

            shouldThrow<RuntimeException> {
                postgresRole(deployment, rolesContext(bucket = null))
            }.message shouldContain ModelConstants.environmentResourceName(fixture.environment)
        }

        @Test
        fun `a deployment into an environment with object storage mints the instance secrets`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            seedBackupRepository(secretService, fixture.environment.id)

            postgresqlStandaloneService.beforeDeploy(fixture.serviceEnvironment, deployConfiguration, adminPermissions())

            secretService.get(SecretType.ServicePostgresqlSuperuserPassword, fixture.serviceEnvironment.id).shouldNotBeNull()
        }

        @Test
        fun `an instance backs up to the bucket of its environment`(modelTestbed: ModelTestbed) {
            val fixture = postgresFixture(modelTestbed)

            val pgbackrest = postgresRole(deployment(modelTestbed, fixture)).pgbackrest.shouldNotBeNull()

            pgbackrest.bucket shouldBe ModelConstants.environmentResourceName(fixture.environment)
            pgbackrest.key shouldBe "AKIAEXAMPLE"
            pgbackrest.keySecret shouldBe "bucket-writer-secret"
            pgbackrest.cipherPass shouldBe "repository-passphrase"
            pgbackrest.region shouldBe awsConfiguration.region
            pgbackrest.endpoint shouldBe "s3.${awsConfiguration.region}.amazonaws.com"
            pgbackrest.repoPath shouldBe
                "/tenants/${fixture.tenant.resourceId.id}/environments/${fixture.environment.resourceId.id}" +
                "/services/${fixture.service.resourceId.id}/pgbackrest/17"
        }

        @Test
        fun `the shipper reads the unit the role installs for the version that was chosen`(modelTestbed: ModelTestbed) {
            val fixture = postgresFixture(modelTestbed)
            val version =
                modelTestbed.servicesRepository
                    .update(fixture.service.id, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "16"), adminPermissions())!!
                    .configurationVersion!!

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = version,
                )

            val vector =
                postgresqlStandaloneService
                    .createResourceGroup(deployment)
                    .resources
                    .single()
                    .shouldBeInstanceOf<AnsibleRoles>()
                    .roles(rolesContext(ModelConstants.environmentResourceName(fixture.environment)))
                    .filterIsInstance<VectorServiceRole>()
                    .single()

            vector.units shouldBe listOf("postgresql@16-${ModelConstants.postgresInstanceResourceName(deployment)}.service")
            val postgres =
                postgresqlStandaloneService
                    .createResourceGroup(deployment)
                    .resources
                    .single()
                    .shouldBeInstanceOf<AnsibleRoles>()
                    .roles(rolesContext(ModelConstants.environmentResourceName(fixture.environment)))
                    .filterIsInstance<PostgresStandaloneRole>()
                    .single()
            vector.logFiles shouldBe listOf("${postgres.logDir}/*.json")
            vector.logFilesFormat shouldBe VectorFileFormat.postgres_json
            vector.logFilesGroup shouldBe PostgresqlStandaloneService.LOG_GROUP
            vector.tenantResourceId shouldBe fixture.tenant.resourceId
            vector.environmentResourceId shouldBe fixture.environment.resourceId
            vector.serviceResourceId shouldBe fixture.service.resourceId
            vector.deploymentResourceId shouldBe deployment.resourceId
            vector.serverResourceId shouldBe fixture.server.resourceId
        }

        @Test
        fun `the databases and users the configuration names are provisioned inside the instance`(modelTestbed: ModelTestbed) {
            val fixture = postgresFixture(modelTestbed)
            val version =
                modelTestbed.servicesRepository
                    .update(
                        fixture.service.id,
                        mapOf(
                            PostgresqlStandaloneServiceConfig.VERSION to "17",
                            PostgresqlStandaloneServiceConfig.DATABASES to
                                listOf(
                                    mapOf(
                                        PostgresqlStandaloneServiceConfig.NAME to "orders",
                                        PostgresqlStandaloneServiceConfig.USERS to
                                            listOf(
                                                mapOf(
                                                    PostgresqlStandaloneServiceConfig.NAME to "reporting",
                                                    PostgresqlStandaloneServiceConfig.ADMIN to false,
                                                    PostgresqlStandaloneServiceConfig.READ to true,
                                                    PostgresqlStandaloneServiceConfig.WRITE to false,
                                                ),
                                            ),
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

            val resources = postgresqlStandaloneService.createResourceGroup(deployment).resources
            val roles = resources.filterIsInstance<AnsibleRoles>().single()

            resources.filterIsInstance<PostgresqlUser>().map { it.name } shouldBe listOf("orders", "orders_admin", "reporting")
            val database = resources.filterIsInstance<PostgresqlDatabase>().single()
            database.name shouldBe "orders"
            database.owner.name shouldBe "orders"

            val adminGrant = resources.filterIsInstance<PostgresqlDatabaseGrant>().single { it.user.name == "orders_admin" }
            adminGrant.database shouldBe database
            adminGrant.admin shouldBe true
            adminGrant.read shouldBe true
            adminGrant.write shouldBe true

            val grant = resources.filterIsInstance<PostgresqlDatabaseGrant>().single { it.user.name == "reporting" }
            grant.database shouldBe database
            grant.admin shouldBe false
            grant.read shouldBe true
            grant.write shouldBe false

            resources.filterIsInstance<PostgresqlUser>().forEach {
                it.password.type shouldBe SecretType.ServicePostgresqlUserPassword(it.name)
                it.password.scope shouldBe fixture.serviceEnvironment.id
            }

            val ordered = ResourceGroup(resources = resources).hierarchicalResourceList()
            listOf(database, grant, adminGrant, *resources.filterIsInstance<PostgresqlUser>().toTypedArray()).forEach {
                ordered.indexOf(roles) shouldBeLessThan ordered.indexOf(it)
            }
            ordered.indexOf(database.owner) shouldBeLessThan ordered.indexOf(database)
            ordered.indexOf(grant.user) shouldBeLessThan ordered.indexOf(grant)
        }

        @Test
        fun `a user two databases share is one role with a grant on each`(modelTestbed: ModelTestbed) {
            val fixture = postgresFixture(modelTestbed)
            val version =
                modelTestbed.servicesRepository
                    .update(
                        fixture.service.id,
                        mapOf(
                            PostgresqlStandaloneServiceConfig.VERSION to "17",
                            PostgresqlStandaloneServiceConfig.DATABASES to
                                listOf(
                                    database("orders", user("reporting", read = true)),
                                    database("invoices", user("reporting", admin = true)),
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

            val resources = postgresqlStandaloneService.createResourceGroup(deployment).resources

            resources.filterIsInstance<PostgresqlUser>().map { it.name } shouldContainExactlyInAnyOrder
                listOf("orders", "orders_admin", "invoices", "invoices_admin", "reporting")

            val grants = resources.filterIsInstance<PostgresqlDatabaseGrant>().filter { it.user.name == "reporting" }
            grants.map { it.database.name } shouldContainExactlyInAnyOrder listOf("orders", "invoices")
            grants.map { it.user }.distinct() shouldHaveSize 1
            grants.single { it.database.name == "invoices" }.admin shouldBe true
            grants.single { it.database.name == "orders" }.read shouldBe true
        }

        @Test
        fun `the instance contributes its own charts, scoped to its machine`() {
            val context = MetricsQueryContext(ServerResourceId("srv000000001"), "{}", "120s")

            val charts = postgresqlStandaloneService.metricCharts(null)

            charts.map { it.id } shouldBe
                listOf(
                    PostgresqlStandaloneService.CONNECTIONS_CHART,
                    PostgresqlStandaloneService.TRANSACTIONS_CHART,
                    PostgresqlStandaloneService.CACHE_CHART,
                    PostgresqlStandaloneService.IO_TIME_CHART,
                    PostgresqlStandaloneService.ROWS_CHART,
                    PostgresqlStandaloneService.DEADLOCKS_CHART,
                    PostgresqlStandaloneService.TEMP_FILES_CHART,
                )
            charts.map { it.style }.toSet() shouldBe setOf(MetricChartStyle.line)

            charts.flatMap { it.lines(context) }.map { it.query }.forEach { query ->
                query shouldContain """server_resource_id="srv000000001""""
                query shouldContain """datname!~"template.*""""
            }
            charts
                .first()
                .lines(context)
                .single()
                .label shouldBe PostgresqlStandaloneService.DATABASE_LABEL
        }

        private fun database(
            name: String,
            vararg users: Map<String, Any>,
        ) = mapOf(PostgresqlStandaloneServiceConfig.NAME to name, PostgresqlStandaloneServiceConfig.USERS to users.toList())

        private fun user(
            name: String,
            admin: Boolean = false,
            read: Boolean = false,
            write: Boolean = false,
        ) = mapOf(
            PostgresqlStandaloneServiceConfig.NAME to name,
            PostgresqlStandaloneServiceConfig.ADMIN to admin,
            PostgresqlStandaloneServiceConfig.READ to read,
            PostgresqlStandaloneServiceConfig.WRITE to write,
        )
    }
