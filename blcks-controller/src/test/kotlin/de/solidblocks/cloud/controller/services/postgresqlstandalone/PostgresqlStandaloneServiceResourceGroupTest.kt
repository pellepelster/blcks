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

/**
 * What a deployment of a postgresql-standalone service provisions: the storage roots, the instance
 * itself and the shipper reading its journal, applied over a lookup of the machine. The machine
 * belongs to the server entity's own resource group; here it is only referenced.
 */
@BackendServiceTest
@DisableJobs
class PostgresqlStandaloneServiceResourceGroupTest
    @Autowired
    constructor(
        private val postgresqlStandaloneService: PostgresqlStandaloneService,
        private val secretService: SecretService,
        private val awsConfiguration: SolidblocksAwsConfiguration,
    ) {
        /** What the block sees when it resolves the machine it applies to. */
        private fun machineRuntime(device: String?) =
            object : ServerResourceRuntime {
                override val ipAddress = "10.0.0.1"
                override val sshUser = "debian"
                override val dataVolumeDevice = device
            }

        /**
         * What the roles block resolves: the machine it applies to, and the bucket the instance
         * backs up into. A null [bucket] is an environment whose bucket is gone from the account.
         */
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

        /**
         * What the diff compares: the markers an apply wrote against the ones the roles it would
         * apply now come to. The group is built afresh for each, and anything in it that is new
         * on every build - the machine's logs token is minted per call - would make the two
         * differ and the roles be applied again on every diff, forever.
         */
        @Test
        fun `the roles fingerprint the same however often the group is built`(modelTestbed: ModelTestbed) {
            val fixture = postgresFixture(modelTestbed)
            // the fixture's document names no version, and a manager refuses to read one without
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

            // the machine's base packages belong to the server's own group, not to a deployment:
            // a service rollout does not upgrade the machine
            applied.filterIsInstance<CommonRole>().shouldBeEmpty()
            // the storage roots have to be there before the cluster is initialised below them.
            // The server's group prepares them too; this one is what orders them before the
            // cluster, because ordering only holds inside a group
            val storage = applied.filterIsInstance<StorageRole>().single()
            storage.volumeDevice shouldBe "/dev/vdb"
            val postgres = applied.filterIsInstance<PostgresStandaloneRole>().single()
            applied.indexOf(storage) shouldBeLessThan applied.indexOf(postgres)

            // the instance is named after the service, so a replacement machine comes up with the
            // cluster the clients already know, and its data lives on the storage that survives
            // the machine. Qualified by the environment, because the unit, the directory and the
            // pgBackRest stanza it names are shared per machine; joined by "_", because systemd
            // reads a "-" in a template unit's instance name as "/"
            postgres.id shouldBe ModelConstants.postgresInstanceResourceName(deployment)
            postgres.id shouldBe "${fixture.environment.resourceId}_${fixture.service.resourceId}"
            postgres.baseDataDir shouldBe
                ModelConstants.deploymentDataDir(StorageType.VOLUME, deployment, StorageConstants.POSTGRESQL_DIRECTORY)
            postgres.password shouldBe "instance-secret"
            // the log lives on the storage that survives the machine, beside the cluster
            // directory rather than inside it - that one is 0700, and the shipper is not postgres
            postgres.logDir shouldBe "${postgres.baseDataDir}/${postgres.id}/logs"
            postgres.port shouldBe PostgresqlStandaloneService.PORT
            // the version the deployment pinned, not the role's own default
            postgres.version shouldBe 17

            // the machine is looked up by the name the provider knows it under, which is made of
            // resource ids - the same name the server's own group provisioned it with
            roles.server
                .shouldBeInstanceOf<LibvirtVmLookup>()
                .name shouldBe ModelConstants.serverResourceName(fixture.server)
            // resolved when the roles run, not read while the group is built
            roles.sshPrivateKey.type shouldBe SecretType.ServerSshPrivateKey
            roles.sshPrivateKey.scope shouldBe fixture.server.id
        }

        /**
         * The role a deployment of the fixture's service installs. The superuser password the
         * manager mints on create has to be there already: the fixture's service was written by
         * the repository, which knows nothing about service types.
         */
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

        /**
         * The fixture's service with everything a deployment of this type needs: the superuser
         * password the manager mints on create - the fixture's service was written by the
         * repository, which knows nothing about service types - and the environment's repository,
         * which an instance of this type always has.
         */
        private fun postgresFixture(modelTestbed: ModelTestbed): ModelTestbed.ServiceFixture {
            val fixture = modelTestbed.serviceFixture()
            secretService.create(SecretType.ServicePostgresqlSuperuserPassword, fixture.serviceEnvironment.id, "instance-secret")
            seedBackupRepository(secretService, fixture.environment.id)
            return fixture
        }

        /** The configuration a deploy of this type is handed; its version names the secrets to mint. */
        private val deployConfiguration = mapOf<String, Any>(PostgresqlStandaloneServiceConfig.VERSION to "17")

        /** A deployment of the fixture's service at the version the role tests roll out. */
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

        /**
         * An environment that cannot back up is caught by the rollout, not by the deploy request:
         * the run fails, the instance keeps the configuration it has, and the next reconcile cycle
         * tries again - by which time the environment's own apply may have put the repository
         * back. An installation with no aws account registered has no writer for a bucket at all,
         * which is the same missing repository.
         */
        @Test
        fun `building the roles fails when the environment lost its repository`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            secretService.create(SecretType.ServicePostgresqlSuperuserPassword, fixture.serviceEnvironment.id, "instance-secret")

            shouldThrow<IllegalStateException> {
                postgresRole(deployment(modelTestbed, fixture))
            }.message shouldContain "nowhere to back up to"
        }

        /**
         * The writer key stays on the environment after the bucket it was made for is deleted from
         * the account, so the roles resolve the bucket rather than name it: one that is not there
         * resolves to nothing and fails the run, instead of rolling out an instance that writes
         * its backups nowhere.
         */
        @Test
        fun `building the roles fails when the bucket is gone from the account`(modelTestbed: ModelTestbed) {
            val fixture = postgresFixture(modelTestbed)
            val deployment = deployment(modelTestbed, fixture)

            shouldThrow<RuntimeException> {
                postgresRole(deployment, rolesContext(bucket = null))
            }.message shouldContain ModelConstants.environmentResourceName(fixture.environment)
        }

        /** The pair's secrets are minted by the deploy, whatever the environment backs up to. */
        @Test
        fun `a deployment into an environment with object storage mints the instance secrets`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            seedBackupRepository(secretService, fixture.environment.id)

            postgresqlStandaloneService.beforeDeploy(fixture.serviceEnvironment, deployConfiguration, adminPermissions())

            secretService.get(SecretType.ServicePostgresqlSuperuserPassword, fixture.serviceEnvironment.id).shouldNotBeNull()
        }

        /**
         * The environment's own bucket and its own writer, not the account credential the
         * controller creates buckets with - that one never reaches a tenant's machine.
         */
        @Test
        fun `an instance backs up to the bucket of its environment`(modelTestbed: ModelTestbed) {
            val fixture = postgresFixture(modelTestbed)

            val pgbackrest = postgresRole(deployment(modelTestbed, fixture)).pgbackrest.shouldNotBeNull()

            pgbackrest.bucket shouldBe ModelConstants.environmentResourceName(fixture.environment)
            pgbackrest.key shouldBe "AKIAEXAMPLE"
            pgbackrest.keySecret shouldBe "bucket-writer-secret"
            pgbackrest.cipherPass shouldBe "repository-passphrase"
            pgbackrest.region shouldBe awsConfiguration.region
            // the region's own endpoint: the global one answers a bucket elsewhere with a redirect
            pgbackrest.endpoint shouldBe "s3.${awsConfiguration.region}.amazonaws.com"
            // the tenant tree, so the instances sharing this bucket cannot write into each
            // other's repository; the major version is last because a backup restores only
            // into the version it was taken from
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

            // the instance is named for its tenant and environment as well as its service, and
            // joined by "_" - systemd would read a "-" in a template unit's instance name as "/"
            vector.units shouldBe listOf("postgresql@16-${ModelConstants.postgresInstanceResourceName(deployment)}.service")
            // the journal holds what systemd says around a start; everything the server itself
            // says goes to its own log, which is the file the shipper is given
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
            // the log belongs to postgres, and the shipper does not run as postgres
            vector.logFilesGroup shouldBe PostgresqlStandaloneService.LOG_GROUP
            vector.tenantResourceId shouldBe fixture.tenant.resourceId
            vector.environmentResourceId shouldBe fixture.environment.resourceId
            vector.serviceResourceId shouldBe fixture.service.resourceId
            vector.deploymentResourceId shouldBe deployment.resourceId
            vector.serverResourceId shouldBe fixture.server.resourceId
        }

        /**
         * Each database brings an owner role named after it, and each user a role and a grant on
         * the database it names. Everything inside the cluster waits for the roles that installed
         * it - there is nothing to connect to before that.
         */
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

            // the database's own role owns it, the admin user blcks creates with it comes beside
            // that, and the configured user owns nothing
            resources.filterIsInstance<PostgresqlUser>().map { it.name } shouldBe listOf("orders", "orders_admin", "reporting")
            val database = resources.filterIsInstance<PostgresqlDatabase>().single()
            database.name shouldBe "orders"
            database.owner.name shouldBe "orders"

            // the admin user is given everything inside its own database, which is what a link
            // hands over - the tenant never configured it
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

            // every role's password is the service's own secret for that role
            resources.filterIsInstance<PostgresqlUser>().forEach {
                it.password.type shouldBe SecretType.ServicePostgresqlUserPassword(it.name)
                it.password.scope shouldBe fixture.serviceEnvironment.id
            }

            // nothing inside the cluster is attempted before the role installed it
            val ordered = ResourceGroup(resources = resources).hierarchicalResourceList()
            listOf(database, grant, adminGrant, *resources.filterIsInstance<PostgresqlUser>().toTypedArray()).forEach {
                ordered.indexOf(roles) shouldBeLessThan ordered.indexOf(it)
            }
            // and the owner is created before the database it owns and before the grant
            ordered.indexOf(database.owner) shouldBeLessThan ordered.indexOf(database)
            ordered.indexOf(grant.user) shouldBeLessThan ordered.indexOf(grant)
        }

        /**
         * A PostgreSQL role belongs to the cluster, so a name two databases list is one role
         * holding a grant on each - not two roles that would each be applied.
         */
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

            // the two owners, their two admin users and the one shared role
            resources.filterIsInstance<PostgresqlUser>().map { it.name } shouldContainExactlyInAnyOrder
                listOf("orders", "orders_admin", "invoices", "invoices_admin", "reporting")

            val grants = resources.filterIsInstance<PostgresqlDatabaseGrant>().filter { it.user.name == "reporting" }
            grants.map { it.database.name } shouldContainExactlyInAnyOrder listOf("orders", "invoices")
            // both grants name the same role resource, so the graph orders them after one create
            grants.map { it.user }.distinct() shouldHaveSize 1
            grants.single { it.database.name == "invoices" }.admin shouldBe true
            grants.single { it.database.name == "orders" }.read shouldBe true
        }

        /**
         * The instance's own readings, beside the machine's: the queries name this machine, leave
         * the databases every cluster is created with out, and read the window they were handed.
         */
        @Test
        fun `the instance contributes its own charts, scoped to its machine`() {
            val context = MetricsQueryContext(ServerResourceId("srv000000001"), "{}", "120s")

            val charts = postgresqlStandaloneService.metricCharts()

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
            // a reading of the instance is a level over time, so every one of them is a line
            charts.map { it.style }.toSet() shouldBe setOf(MetricChartStyle.line)

            charts.flatMap { it.lines(context) }.map { it.query }.forEach { query ->
                query shouldContain """server_resource_id="srv000000001""""
                query shouldContain """datname!~"template.*""""
            }
            // a database appears as a line without anybody listing them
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
