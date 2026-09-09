package de.solidblocks.cloud.controller.tenant

import de.solidblocks.cloud.api.TestProvisionerContext
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.controller.providers.aws.AwsProviderService
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantsRepository
import de.solidblocks.infra.test.SolidblocksTest
import de.solidblocks.infra.test.SolidblocksTestContext
import de.solidblocks.provisioner.aws.iam.AwsIamUserLookup
import de.solidblocks.provisioner.aws.iam.AwsIamUserProvisioner
import de.solidblocks.provisioner.aws.s3.AwsS3BucketLookup
import de.solidblocks.provisioner.aws.s3.AwsS3BucketProvisioner
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import kotlinx.coroutines.runBlocking
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import java.time.Duration.ofSeconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration

/**
 * The tenant delete against a real AWS account: a tenant is created, its environment provisions the
 * backup bucket and the IAM user that writes to it, the delete is asked for, and the run waits for
 * it to finish.
 *
 * What it pins down is what the delete leaves: the bucket outlives the account
 * ([de.solidblocks.cloud.api.resources.BaseInfrastructureResource.preventDestroy]) and its writer
 * does not, so the backups are still there and nothing can write to them.
 *
 * The tenant row going away is the finish line. The purge is the last thing the wipe does, so a
 * tenant that is gone is one whose families all reported themselves done.
 *
 * No machines: with no servers in the environment the resource group is the bucket and its writer,
 * so this test needs an AWS account and nothing else. It costs one bucket, which the test harness
 * removes afterwards - blcks itself no longer does.
 */
@SpringBootTest(classes = [BackendServiceTestConfiguration::class])
@ActiveProfiles("test")
@Tag("integration")
@ExtendWith(ModelTestbedExtension::class, SolidblocksTest::class)
class TenantDeleteIntegrationTest
    @Autowired
    constructor(
        private val tenantService: TenantService,
        private val awsProviderService: AwsProviderService,
        private val tenantsRepository: TenantsRepository,
    ) {
        private val accessKeyId = System.getenv("AWS_ACCESS_KEY_ID")

        private val secretAccessKey = System.getenv("AWS_SECRET_ACCESS_KEY")

        private val region = System.getenv("AWS_REGION")

        private val buckets = AwsS3BucketProvisioner(accessKeyId, secretAccessKey, region)

        private val iamUsers = AwsIamUserProvisioner(accessKeyId, secretAccessKey)

        @Test
        fun `a tenant delete takes the writer of the backup bucket and keeps the bucket`(
            modelTestbed: ModelTestbed,
            context: SolidblocksTestContext,
        ) {
            val aws = context.aws()

            awsProviderService.create("aws-account", accessKeyId, secretAccessKey, adminPermissions())

            val tenant = tenantService.create(randomName("tenant"), adminPermissions())
            val environment = tenant.environments.single()

            // The bucket and the user carry the same name. Registered with the harness before they
            // exist, so a run that fails anywhere below still leaves nothing to be paid for.
            val name = ModelConstants.environmentResourceName(environment)
            aws.trackBucket(name)
            aws.trackIamUser(name)

            // The environment's first apply, which is what makes them. Both, not the bucket alone:
            // the bucket is created first and the user right after it, so a wait that ends with the
            // bucket ends in the middle of the apply.
            await withPollInterval (ofSeconds(5)) atMost (5.minutes.toJavaDuration()) until {
                bucketExists(name) != null && iamUserExists(name) != null
            }

            tenantService.requestDeletion(tenant.name, adminPermissions()).shouldNotBeNull()

            // the purge is the last step of the wipe, so the row is gone once the delete is through
            await withPollInterval (ofSeconds(5)) atMost (10.minutes.toJavaDuration()) until {
                tenantsRepository.get(tenant.id, adminPermissions()) == null
            }

            // the backups outlive the account, and nothing can write to them any more
            bucketExists(name).shouldNotBeNull()
            iamUserExists(name).shouldBeNull()
        }

        /** The lookup without the wait a miss pays, because this asks whether the bucket is there now. */
        private fun bucketExists(name: String) = runBlocking { buckets.lookupInternal(AwsS3BucketLookup(name)) }

        private fun iamUserExists(name: String) = runBlocking { iamUsers.lookup(AwsIamUserLookup(name), LOOKUP_CONTEXT) }

        companion object {
            /** The AWS provisioners read their credentials from their own fields, not from this. */
            private val LOOKUP_CONTEXT = TestProvisionerContext(emptyList())
        }
    }
