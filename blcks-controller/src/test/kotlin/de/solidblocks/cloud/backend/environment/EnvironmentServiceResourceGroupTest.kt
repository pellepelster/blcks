package de.solidblocks.cloud.backend.environment

import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ResourceLabels
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.network.PrivateNetwork
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import de.solidblocks.provisioner.aws.iam.AwsIamPolicies
import de.solidblocks.provisioner.aws.iam.AwsIamUser
import de.solidblocks.provisioner.aws.s3.AwsS3Bucket
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetwork
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnet
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * The network an environment provisions as its own resource group. It comes from the providers of
 * its servers, so it appears once a server sits on a provider that has networks. The resources are
 * built here, never applied.
 */
@BackendServiceTest
@DisableJobs
class EnvironmentServiceResourceGroupTest
    @Autowired
    constructor(
        private val environmentService: EnvironmentService,
        private val secretService: SecretService,
    ) {
        @Test
        fun `an environment without servers provisions nothing`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()

            val group = environmentService.createResourceGroup(fixture.environment)

            group.name shouldBe "environment-${fixture.environment.resourceId}"
            group.resources.shouldBeEmpty()
        }

        @Test
        fun `an environment with libvirt servers only provisions nothing`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            environmentService.createResourceGroup(fixture.environment).resources.shouldBeEmpty()
        }

        @Test
        fun `an environment with a hetzner server provisions its network and subnet under its resource name`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val hetzner = modelTestbed.providersRepository.create("hetzner", "hetzner-cloud", adminPermissions())
            val serverType = modelTestbed.serverTypeFixture(hetzner).serverType
            modelTestbed.environmentServersRepository.create(serverType.id, "server-1", fixture.environment.id, adminPermissions())
            modelTestbed.environmentServersRepository.create(serverType.id, "server-2", fixture.environment.id, adminPermissions())

            val group = environmentService.createResourceGroup(fixture.environment)

            group.name shouldBe "environment-${fixture.environment.resourceId}"
            // one network for the provider, however many servers sit on it
            val network = group.resources.filterIsInstance<HetznerNetwork>().single()
            network.name shouldBe ModelConstants.environmentResourceName(fixture.environment)
            network.name shouldBe "${fixture.tenant.resourceId}-${fixture.environment.resourceId}"
            network.ipRange shouldBe "10.0.0.0/16"

            // the name says nothing to whoever reads it at the provider, so the names travel
            // beside it as labels
            network.labels shouldBe ResourceLabels.environment(fixture.environment)

            // hetzner puts no machine into a network that has no subnet, so the two come together;
            // one subnet holds however many machines the environment has
            val subnet = group.resources.filterIsInstance<HetznerSubnet>().single()
            subnet.subnet shouldBe PrivateNetwork.SUBNET
            subnet.network.isLookupFor(network) shouldBe true

            // the destroy of the environment has to remove the network, which protection refuses
            network.protected shouldBe false
        }

        @Test
        fun `an environment provisions a bucket and its writer once an aws account is registered`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            modelTestbed.providersRepository.create("aws-account", "aws", adminPermissions())

            val group = environmentService.createResourceGroup(fixture.environment)

            val bucket = group.resources.filterIsInstance<AwsS3Bucket>().single()
            bucket.name shouldBe ModelConstants.environmentResourceName(fixture.environment)
            bucket.name shouldBe "${fixture.tenant.resourceId}-${fixture.environment.resourceId}"

            val user = group.resources.filterIsInstance<AwsIamUser>().single()
            user.name shouldBe bucket.name
            // an inline policy is a document below its user, and the pair is unique already
            user.policyName shouldBe user.name
            // created after the bucket it is given access to, and given access to that one only
            user.dependsOn.map { it.name } shouldBe listOf(bucket.name)
            user.inlinePolicy shouldBe AwsIamPolicies.bucketWritePolicy(bucket.arn)

            // both are tagged with what their name no longer says
            bucket.labels shouldBe ResourceLabels.environment(fixture.environment)
            user.labels shouldBe bucket.labels
        }

        /**
         * A backup is what a tenant wants back after everything else is gone, so the destroy of the
         * environment leaves the bucket. The writer is not kept and goes first, because it depends
         * on the bucket, so nothing can write to the backups afterwards.
         */
        @Test
        fun `the backup bucket outlives the environment and its writer does not`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            modelTestbed.providersRepository.create("aws-account", "aws", adminPermissions())

            val group = environmentService.createResourceGroup(fixture.environment)

            group.resources
                .filterIsInstance<AwsS3Bucket>()
                .single()
                .preventDestroy shouldBe true
            group.resources
                .filterIsInstance<AwsIamUser>()
                .single()
                .preventDestroy shouldBe false
        }

        @Test
        fun `an environment provisions no bucket while no aws account is registered`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()

            val group = environmentService.createResourceGroup(fixture.environment)

            group.resources.filterIsInstance<AwsS3Bucket>().shouldBeEmpty()
            group.resources.filterIsInstance<AwsIamUser>().shouldBeEmpty()
        }

        /**
         * The lookup the environment's health check and every deployment that backs up resolve -
         * the same bucket the group above provisions, named the same way.
         */
        @Test
        fun `the backup bucket is the one the environment provisions`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            modelTestbed.providersRepository.create("aws-account", "aws", adminPermissions())

            environmentService.backupBucket(fixture.environment)?.name shouldBe ModelConstants.environmentResourceName(fixture.environment)
        }

        /** No account, no bucket for any environment, so there is nothing to look up or to miss. */
        @Test
        fun `an environment has no backup bucket while no aws account is registered`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()

            environmentService.backupBucket(fixture.environment).shouldBeNull()
        }

        /**
         * Registering the account names the bucket, so every environment is named one before an
         * apply made it. The health check reads the provisioned one, so that window reports
         * nothing: an environment on its way to a bucket has not lost one.
         */
        @Test
        fun `an environment whose bucket is not provisioned yet has none to lose`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            modelTestbed.providersRepository.create("aws-account", "aws", adminPermissions())

            environmentService.backupBucket(fixture.environment).shouldNotBeNull()
            environmentService.provisionedBackupBucket(fixture.environment).shouldBeNull()
        }

        /**
         * The apply leaves the writer's key behind with the bucket, and it outlives a bucket
         * deleted from the account, so its absence separates an environment that never had a bucket
         * from one whose bucket went missing.
         */
        @Test
        fun `an environment that was provisioned with a bucket keeps reporting it`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            modelTestbed.providersRepository.create("aws-account", "aws", adminPermissions())
            secretService.create(SecretType.EnvironmentAwsAccessKeyId, fixture.environment.id, "AKIAEXAMPLE")

            environmentService.provisionedBackupBucket(fixture.environment)?.name shouldBe
                ModelConstants.environmentResourceName(fixture.environment)
        }

        @Test
        fun `two aws accounts are refused rather than picked between`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            modelTestbed.providersRepository.create("aws-a", "aws", adminPermissions())
            modelTestbed.providersRepository.create("aws-b", "aws", adminPermissions())

            shouldThrow<IllegalStateException> { environmentService.createResourceGroup(fixture.environment) }
        }

        @Test
        fun `servers on two providers of the same type are refused rather than provisioned`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            listOf("hetzner-a", "hetzner-b").forEach { name ->
                val provider = modelTestbed.providersRepository.create(name, "hetzner-cloud", adminPermissions())
                val serverType = modelTestbed.serverTypeFixture(provider).serverType
                modelTestbed.environmentServersRepository.create(serverType.id, "server-$name", fixture.environment.id, adminPermissions())
            }

            shouldThrow<IllegalStateException> { environmentService.createResourceGroup(fixture.environment) }
        }
    }
