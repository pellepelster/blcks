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

            val name = ModelConstants.environmentResourceName(environment)
            aws.trackBucket(name)
            aws.trackIamUser(name)

            await withPollInterval (ofSeconds(5)) atMost (5.minutes.toJavaDuration()) until {
                bucketExists(name) != null && iamUserExists(name) != null
            }

            tenantService.requestDeletion(tenant.name, adminPermissions()).shouldNotBeNull()

            await withPollInterval (ofSeconds(5)) atMost (10.minutes.toJavaDuration()) until {
                tenantsRepository.get(tenant.id, adminPermissions()) == null
            }

            bucketExists(name).shouldNotBeNull()
            iamUserExists(name).shouldBeNull()
        }

        private fun bucketExists(name: String) = runBlocking { buckets.lookupInternal(AwsS3BucketLookup(name)) }

        private fun iamUserExists(name: String) = runBlocking { iamUsers.lookup(AwsIamUserLookup(name), LOOKUP_CONTEXT) }

        companion object {
            private val LOOKUP_CONTEXT = TestProvisionerContext(emptyList())
        }
    }
