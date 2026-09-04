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
 * A `postgresql-standalone` instance always backs up, and its repository is object storage the
 * local stack does not hold - so a test that deploys one, on its own or as the database another
 * service links to, needs a real aws account. Without one the rollout fails on the repository it
 * cannot resolve rather than coming up without backups
 * (`PostgresqlStandaloneService.pgbackrestConfig`), which is why [CONFIGURED] is a reason to skip
 * such a test rather than something to work around.
 *
 * Shared rather than per test class: the account, the wait and the cleanup are the same wherever
 * an instance of that type is deployed, and a bucket left behind is paid for either way.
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
     * Registers the account as a provider, which is what gives every environment of the
     * installation a bucket and an IAM user of its own to write it. Does nothing when no account
     * is configured, so a caller seeds its providers the same way either way.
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
     * Waits until [environment] holds the repository a deployment that backs up needs - the
     * bucket writer's key and the passphrase the repository is encrypted with.
     *
     * The bucket and its writer are provisioned by the environment's own apply, which runs on the
     * diff's timer rather than with the request that created the environment. The environment a
     * registration makes is older than the provider a test registers after it, so the first apply
     * with a bucket in it is a later one still - and until it has run, a rollout fails on the
     * repository it cannot resolve.
     *
     * Read from the secrets directly because that is where the apply puts them; no api reports a
     * bucket writer's key, and none should.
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
     * The environments are named rather than looked up: the tenant is gone by the time this runs,
     * and it has to be - the environment's diff re-creates a bucket that is missing, so deleting
     * one under a live environment deletes nothing for longer than a moment.
     *
     * Best effort by way of [de.solidblocks.infra.test.aws.AwsTestContext], which is built for
     * removing what a test did not create itself.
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
