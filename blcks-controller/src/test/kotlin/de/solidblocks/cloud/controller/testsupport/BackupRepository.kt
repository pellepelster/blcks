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
     * Deletes the bucket and the writer of every environment of [tenantResourceId].
     *
     * The controller names a bucket after the environment's resource name,
     * `<tenant resource id>-<environment resource id>` (see `EnvironmentService.backupBucket`),
     * and the writer of a bucket after the bucket. Thus every bucket of one tenant carries the
     * tenant's resource id, and they are read back by that prefix rather than from a list of
     * environments the caller keeps - which cannot name the resource ids the controller gave.
     */
    fun deleteObjectStorage(tenantResourceId: String) {
        if (!CONFIGURED) return

        val resources = awsTestContext()
        resources.bucketNames("$tenantResourceId-").forEach {
            resources.trackBucket(it)
            resources.trackIamUser(it)
        }
        resources.afterAll()
    }

    /**
     * Asks [admin] for the delete of [tenant], waits for it, and takes the object storage of
     * [tenantResourceId] afterwards. What a deployment integration test runs after every test.
     *
     * The delete request only records the wish: the tenant's destroy job then undeploys what the
     * tenant runs, and the undeploy of a `postgresql-standalone` instance writes a final backup
     * into the bucket before the instance goes. A bucket emptied while that backup runs leaves the
     * pgBackRest repository half there, and the `stanza-create` of the undeploy reads a repository
     * with a `backup.info` and no `archive.info` as corrupt, fails on it, and fails the destroy job
     * with it. The environment's diff also re-creates a bucket deleted under a tenant that is still
     * alive, which leaves a bucket behind to be paid for.
     *
     * The wait ends when the tenant is gone: the purge is the last step of the wipe, so a tenant
     * that no longer answers is one whose deployments are undeployed and whose jobs have stopped.
     *
     * The object storage goes even when the wait runs out, because a bucket left behind costs money
     * whatever state the tenant is in.
     */
    fun deleteTenantAndItsObjectStorage(
        admin: ApiClient,
        tenant: String,
        tenantResourceId: String,
    ) {
        runCatching { admin.delete("/api/v1/admin/tenants/$tenant") }

        runCatching {
            await atMost DELETE_TIMEOUT withPollInterval ofSeconds(5) until { !tenantExists(admin, tenant) }
        }

        deleteObjectStorage(tenantResourceId)
    }

    /**
     * Whether the installation still holds a tenant named [tenant], read from the admin listing
     * page by page. Paged rather than read from one page, because the listing holds every tenant of
     * the installation and a run leaves more of them than one page carries.
     */
    private fun tenantExists(
        admin: ApiClient,
        tenant: String,
    ): Boolean {
        var page = 0

        while (true) {
            val items =
                admin
                    .get("/api/v1/admin/tenants?page=$page&pageSize=$PAGE_SIZE")
                    .successful()
                    .json()["items"]

            if (items.isEmpty) return false
            if (items.any { it["name"].asText() == tenant }) return true

            page++
        }
    }

    /** How long [deleteTenantAndItsObjectStorage] waits, the wait `TenantDeleteIntegrationTest` gives the delete. */
    private val DELETE_TIMEOUT = ofMinutes(10)

    /** The page size of the admin tenant listing, which is the largest the endpoint accepts. */
    private const val PAGE_SIZE = 200
}
