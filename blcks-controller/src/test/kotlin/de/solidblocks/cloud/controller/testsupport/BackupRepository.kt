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

object BackupRepository {
    private val accessKeyId: String? = System.getenv("AWS_ACCESS_KEY_ID")

    private val secretAccessKey: String? = System.getenv("AWS_SECRET_ACCESS_KEY")

    val CONFIGURED = !accessKeyId.isNullOrBlank() && !secretAccessKey.isNullOrBlank()

    const val REQUIREMENT = "needs AWS_ACCESS_KEY_ID and AWS_SECRET_ACCESS_KEY for the backup repository"

    const val PROVIDER = "aws-test"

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

    fun deleteObjectStorage(tenantResourceId: String) {
        if (!CONFIGURED) return

        val resources = awsTestContext()
        resources.bucketNames("$tenantResourceId-").forEach {
            resources.trackBucket(it)
            resources.trackIamUser(it)
        }
        resources.afterAll()
    }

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

    private val DELETE_TIMEOUT = ofMinutes(10)

    private const val PAGE_SIZE = 200
}
