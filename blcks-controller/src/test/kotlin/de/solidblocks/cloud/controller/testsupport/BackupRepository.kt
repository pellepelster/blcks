package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import de.solidblocks.infra.test.aws.awsTestContext
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds

/**
 * The object storage a deployment integration test needs, for the service types that back up.
 *
 * A `postgresql-standalone` instance always backs up into object storage the local stack does not
 * hold, so a test that deploys one needs a real aws account. Without one the deployment fails on
 * the repository it cannot resolve (`PostgresqlStandaloneService.pgbackrestConfig`), so
 * [CONFIGURED] is a reason to skip such a test.
 *
 * Shared rather than per test class: the account, the wait and the cleanup are the same wherever
 * such an instance is deployed.
 */
object BackupRepository {
    private val accessKeyId: String? = System.getenv("AWS_ACCESS_KEY_ID")

    private val secretAccessKey: String? = System.getenv("AWS_SECRET_ACCESS_KEY")

    /** Whether an account is configured. A test that deploys an instance is skipped without one. */
    val CONFIGURED = !accessKeyId.isNullOrBlank() && !secretAccessKey.isNullOrBlank()

    /** What a skipped test reports it is missing. */
    const val REQUIREMENT = "needs AWS_ACCESS_KEY_ID and AWS_SECRET_ACCESS_KEY for the backup repository"

    /** The provider name the environments' object storage is provisioned under. */
    const val PROVIDER = "aws-test"

    /**
     * Registers the account as a provider, which gives every environment a bucket and an IAM user
     * to write it. Does nothing when no account is configured.
     */
    fun seedProvider(admin: ApiClient) {
        if (!CONFIGURED) return

        admin
            .post(
                "/api/v1/admin/providers/aws",
                mapOf(
                    "name" to PROVIDER,
                    "accessKeyId" to accessKeyId,
                    "secretAccessKey" to secretAccessKey,
                ),
            ).successful()
    }

    /**
     * Waits until [environment] holds what a deployment that backs up needs: the bucket writer's
     * key and the repository passphrase.
     *
     * The environment's own apply provisions the bucket and its writer, on the diff's timer rather
     * than with the create request. Until it has run, a deployment fails on the repository it
     * cannot resolve.
     *
     * Read from the secrets directly, because no api reports a bucket writer's key.
     */
    fun awaitOn(
        secretService: SecretService,
        environment: EnvironmentId,
    ) {
        await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
            secretService.get(SecretType.EnvironmentAwsAccessKeyId, environment) != null &&
                secretService.get(SecretType.EnvironmentAwsSecretAccessKey, environment) != null &&
                secretService.get(SecretType.EnvironmentBackupEncryptionKey, environment) != null
        }
    }

    /**
     * Deletes the bucket and the writer each of [environments] of [tenant] was given.
     *
     * The environments are named rather than looked up, because the tenant is gone by then - the
     * environment's diff re-creates a missing bucket within moments.
     *
     * Best effort by way of [de.solidblocks.infra.test.aws.AwsTestContext].
     */
    fun deleteObjectStorage(
        tenant: String,
        environments: Collection<String>,
    ) {
        if (!CONFIGURED) return

        val resources = awsTestContext()
        environments.forEach { environment ->
            // one bucket per environment, and one writer per bucket, both carrying its name
            val bucket = "$tenant-$environment"
            resources.trackBucket(bucket)
            resources.trackIamUser(bucket)
        }
        resources.afterAll()
    }
}
