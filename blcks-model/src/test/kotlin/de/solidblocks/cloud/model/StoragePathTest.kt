package de.solidblocks.cloud.model

import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentInstanceId
import de.solidblocks.base.entities.DeploymentInstanceResourceId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.HealthId
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.LogsProjectId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.StatusId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentInstanceEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/**
 * The storage layout as one overview - see doc/architecture/STORAGE.md. Every path the system writes to is
 * built by the functions exercised here, so a layout change that was not meant shows up as a
 * failure rather than as bytes appearing somewhere new.
 */
class StoragePathTest {
    @Test
    fun `a storage type is mounted at its own root`() {
        ModelConstants.storageRoot(StorageType.LOCAL) shouldBe "/storage/local"
        ModelConstants.storageRoot(StorageType.VOLUME) shouldBe "/storage/volume"
    }

    @Test
    fun `data and backup are the only roots below a mount point`() {
        ModelConstants.dataRoot(StorageType.VOLUME) shouldBe "/storage/volume/data"
        ModelConstants.backupRoot(StorageType.VOLUME) shouldBe "/storage/volume/backup"
    }

    @Test
    fun `data belonging to no tenant is filed by what wrote it`() {
        ModelConstants.platformDataDir(StorageType.VOLUME, StorageConstants.CADDY_DIRECTORY) shouldBe
            "/storage/volume/data/caddy"
        ModelConstants.platformDataDir(StorageType.VOLUME, StorageConstants.POSTGRESQL_DIRECTORY) shouldBe
            "/storage/volume/data/postgresql"
        // the default of `solidblocks.static-dir`, which the ingress caddy serves from
        ModelConstants.platformDataDir(StorageType.VOLUME, StorageConstants.STATIC_DIRECTORY) shouldBe
            "/storage/volume/data/static"
    }

    @Test
    fun `a deployment's data carries its environment and its service`() {
        ModelConstants.deploymentDataDir(StorageType.LOCAL, DEPLOYMENT, StorageConstants.POSTGRESQL_DIRECTORY) shouldBe
            "/storage/local/data/tenants/tenant-rid/environments/environment-rid/services/service-rid/postgresql"
    }

    @Test
    fun `a repository is the same path below the backup root`() {
        ModelConstants.deploymentBackupDir(StorageType.LOCAL, DEPLOYMENT, StorageConstants.PGBACKREST_DIRECTORY) shouldBe
            "/storage/local/backup/tenants/tenant-rid/environments/environment-rid/services/service-rid/pgbackrest"
    }

    /**
     * The same tree, in the environment's bucket rather than on a machine: a bucket is a root of
     * its own, so the repository path is the machine path without one.
     */
    @Test
    fun `a backup repository in object storage follows the same tenant tree`() {
        ModelConstants.pgbackrestRepositoryPath(DEPLOYMENT, version = 17) shouldBe
            "/tenants/tenant-rid/environments/environment-rid/services/service-rid/pgbackrest/17"
    }

    /** A major version restores only into itself, so each keeps a repository of its own. */
    @Test
    fun `two major versions of one instance are two repositories`() {
        ModelConstants.pgbackrestRepositoryPath(DEPLOYMENT, version = 17) shouldNotBe
            ModelConstants.pgbackrestRepositoryPath(DEPLOYMENT, version = 18)
    }

    @Test
    fun `a page is served from the directory its blob address renders to`() {
        ModelConstants.pageDataDir(
            "/srv/pages",
            TenantResourceId("tenant-rid"),
            EnvironmentResourceId("environment-rid"),
            ServiceResourceId("service-rid"),
        ) shouldBe "/srv/pages/tenants/tenant-rid/environments/environment-rid/services/service-rid/s3/data"
    }

    @Test
    fun `a trailing slash on the root does not double up`() {
        ModelConstants.pageDataDir(
            "/srv/pages/",
            TenantResourceId("tenant-rid"),
            EnvironmentResourceId("environment-rid"),
            ServiceResourceId("service-rid"),
        ) shouldBe "/srv/pages/tenants/tenant-rid/environments/environment-rid/services/service-rid/s3/data"
    }

    @Test
    fun `a data type that would escape its directory is refused`() {
        shouldThrow<IllegalArgumentException> {
            ModelConstants.platformDataDir(StorageType.VOLUME, "../etc")
        }
        shouldThrow<IllegalArgumentException> {
            ModelConstants.deploymentDataDir(StorageType.LOCAL, DEPLOYMENT, "postgresql/data")
        }
    }

    companion object {
        private val ID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        private val TIMESTAMP = Instant.parse("2026-01-01T00:00:00Z")

        private val TENANT =
            TenantEntityReference(TenantId(ID), TenantResourceId("tenant-rid"), TenantName("acme"), LogsAccountId(1))

        private val RESOURCE_GROUP =
            ResourceGroupEntityReference(
                ResourceGroupId(ID),
                ResourceGroupResourceId("resource-group-rid"),
                ResourceGroupName("apps"),
                TENANT,
            )

        private val ENVIRONMENT =
            EnvironmentEntityReference(
                EnvironmentId(ID),
                EnvironmentResourceId("environment-rid"),
                EnvironmentName("production"),
                TENANT,
                LogsProjectId(1),
            )

        private val SERVICE =
            ServiceEntityReference(
                ServiceId(ID),
                ServiceResourceId("service-rid"),
                ServiceName("website"),
                "pages",
                0,
                RESOURCE_GROUP,
            )

        private val DEPLOYMENT =
            DeploymentEntity(
                id = DeploymentId(ID),
                resourceId = DeploymentResourceId("deployment-rid"),
                service = SERVICE,
                instances =
                    listOf(
                        DeploymentInstanceEntity(
                            id = DeploymentInstanceId(ID),
                            resourceId = DeploymentInstanceResourceId("deployment-instance-rid"),
                            deployment =
                                DeploymentEntityReference(
                                    DeploymentId(ID),
                                    DeploymentResourceId("deployment-rid"),
                                ),
                            server = ServerEntityReference(ServerId(ID), ServerResourceId("server-rid"), ServerName("web-1")),
                            role = "default",
                            index = 0,
                            created = TIMESTAMP,
                            updated = null,
                        ),
                    ),
                version = 1,
                supersededBy = null,
                environment = ENVIRONMENT,
                created = TIMESTAMP,
                deletionRequested = null,
                deleted = null,
                health = HealthEntity(HealthId(ID), ID, HealthStatus.healthy, TIMESTAMP),
                status = StatusEntity(StatusId(ID), ID, DeploymentStatus.idle, TIMESTAMP),
            )
    }
}
