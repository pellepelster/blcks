package de.solidblocks.cloud.model.tenants

import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.ANSIBLE_EVENTS
import de.solidblocks.cloud.model.db.tables.references.ARTIFACTS
import de.solidblocks.cloud.model.db.tables.references.CONNECT_DEVICES
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENT_INSTANCES
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENT_SECRETS
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.db.tables.references.ENTITY_HEALTH
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.MAINTENANCE_WINDOWS
import de.solidblocks.cloud.model.db.tables.references.PROVIDERS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SECRETS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVER_SYFT_REPORTS
import de.solidblocks.cloud.model.db.tables.references.SERVER_TYPES
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ARTIFACTS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_CONFIGURATIONS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_DOMAINS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ENVIRONMENT_SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINKS
import de.solidblocks.cloud.model.db.tables.references.SHEDLOCK
import de.solidblocks.cloud.model.db.tables.references.TAKEOUTS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.Record
import org.jooq.Table
import org.jooq.TableField
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Deletes every row belonging to a tenant in one transaction. Owned by the wipe that closes a
 * tenant delete (`TenantService.wipe`) alone, and it bypasses the per-entity services and their
 * invariants, because the whole graph goes at once.
 *
 * Every table is in exactly one of [PURGED], [PURGED_WITHOUT_KEY] and [GLOBAL], and
 * `TenantPurgeRepositoryTest` holds the three lists against the schema, so a table added without
 * being placed fails the build. The rows are collected from the column that names the tenant most
 * directly rather than by walking the graph, which once left an environment's servers behind.
 */
@Repository
class TenantPurgeRepository(
    private val dsl: DSLContext,
) {
    data class PurgeResult(
        /** Every deleted entity's uuid, for cleanups keyed by id (quartz jobs). */
        val entityIds: List<UUID>,
    )

    @Transactional
    fun purge(tenant: TenantId): PurgeResult {
        val id = tenant.uuid

        val users = ids(USERS, USERS.ID, USERS.TENANT.eq(id))
        val resourceGroups = ids(RESOURCE_GROUPS, RESOURCE_GROUPS.ID, RESOURCE_GROUPS.TENANT.eq(id))
        val environments = ids(ENVIRONMENTS, ENVIRONMENTS.ID, ENVIRONMENTS.TENANT.eq(id))
        // assigned to the tenant, or to one of its environments
        val servers = ids(SERVERS, SERVERS.ID, SERVERS.TENANT.eq(id).or(SERVERS.ENVIRONMENT.`in`(environments)))
        // soft-deleted ones included: their configurations and artifacts are still rows
        val services = ids(SERVICES, SERVICES.ID, SERVICES.TENANT.eq(id))
        val deployments = ids(DEPLOYMENTS, DEPLOYMENTS.ID, DEPLOYMENTS.TENANT.eq(id))
        val domains = ids(DOMAINS, DOMAINS.ID, DOMAINS.TENANT.eq(id))
        val serviceEnvironments =
            ids(SERVICE_ENVIRONMENTS, SERVICE_ENVIRONMENTS.ID, SERVICE_ENVIRONMENTS.TENANT.eq(id))
        val takeouts = ids(TAKEOUTS, TAKEOUTS.ID, TAKEOUTS.DEPLOYMENT.`in`(deployments))
        val deploymentInstances =
            ids(DEPLOYMENT_INSTANCES, DEPLOYMENT_INSTANCES.ID, DEPLOYMENT_INSTANCES.DEPLOYMENT.`in`(deployments))
        val serviceEnvironmentServers =
            ids(
                SERVICE_ENVIRONMENT_SERVERS,
                SERVICE_ENVIRONMENT_SERVERS.ID,
                SERVICE_ENVIRONMENT_SERVERS.SERVICE_ENVIRONMENT.`in`(serviceEnvironments),
            )
        val connectDevices = ids(CONNECT_DEVICES, CONNECT_DEVICES.ID, CONNECT_DEVICES.TENANT.eq(id))

        // ansible events are keyed by the deployment's resource id, not its uuid
        val deploymentResourceIds =
            dsl
                .select(DEPLOYMENTS.RESOURCE_ID)
                .from(DEPLOYMENTS)
                .where(DEPLOYMENTS.ID.`in`(deployments))
                .fetch(DEPLOYMENTS.RESOURCE_ID)
                .filterNotNull()

        val entityIds =
            listOf(id) + users + resourceGroups + environments + servers + services + deployments +
                serviceEnvironments + domains + takeouts + connectDevices + deploymentInstances +
                serviceEnvironmentServers

        // the tables no foreign key reaches, each by what it keys on
        dsl.deleteFrom(ENTITY_STATUS).where(ENTITY_STATUS.ENTITY.`in`(entityIds)).execute()
        dsl.deleteFrom(ENTITY_HEALTH).where(ENTITY_HEALTH.ENTITY.`in`(entityIds)).execute()
        dsl.deleteFrom(ANSIBLE_EVENTS).where(ANSIBLE_EVENTS.DEPLOYMENT_RESOURCE_ID.`in`(deploymentResourceIds)).execute()

        // then the graph, leaves first, in the order of PURGED
        val deletions: List<Pair<Table<*>, Condition>> =
            listOf(
                SECRETS to
                    SECRETS.ENVIRONMENT
                        .`in`(environments)
                        .or(SECRETS.SERVER.`in`(servers))
                        .or(SECRETS.SERVICE.`in`(services))
                        .or(SECRETS.SERVICE_ENVIRONMENT.`in`(serviceEnvironments))
                        .or(SECRETS.SERVICE_ENVIRONMENT_SERVER.`in`(serviceEnvironmentServers)),
                // a line is filed under every level it touches, and under its actor
                ACTIVITY_LOG to
                    ACTIVITY_LOG.TENANT
                        .eq(id)
                        .or(ACTIVITY_LOG.RESOURCE_GROUP.`in`(resourceGroups))
                        .or(ACTIVITY_LOG.ENVIRONMENT.`in`(environments))
                        .or(ACTIVITY_LOG.SERVICE.`in`(services))
                        .or(ACTIVITY_LOG.DEPLOYMENT.`in`(deployments))
                        .or(ACTIVITY_LOG.SERVER.`in`(servers))
                        .or(ACTIVITY_LOG.DOMAIN.`in`(domains))
                        .or(ACTIVITY_LOG.ACTOR.`in`(users)),
                TAKEOUTS to TAKEOUTS.ID.`in`(takeouts),
                // an instance names its deployment and its server, so it goes before both
                DEPLOYMENT_INSTANCES to DEPLOYMENT_INSTANCES.ID.`in`(deploymentInstances),
                // the secret generations a deployment pinned; they name only their deployment,
                // and the secrets themselves are already gone by here
                DEPLOYMENT_SECRETS to DEPLOYMENT_SECRETS.DEPLOYMENT.`in`(deployments),
                DEPLOYMENTS to DEPLOYMENTS.ID.`in`(deployments),
                // after the secrets scoped to them, before the pairs and servers they name
                SERVICE_ENVIRONMENT_SERVERS to SERVICE_ENVIRONMENT_SERVERS.ID.`in`(serviceEnvironmentServers),
                // after the secrets scoped to them, before the services, environments and servers they name
                SERVICE_ENVIRONMENTS to SERVICE_ENVIRONMENTS.ID.`in`(serviceEnvironments),
                SERVICE_DOMAINS to SERVICE_DOMAINS.TENANT.eq(id),
                SERVICE_LINKS to SERVICE_LINKS.TENANT.eq(id),
                // the links before the artifacts and configurations they reference; those after
                // the deployments that pin them, before the services that own them. The blobs go
                // with the tenant's storage directory (see TenantStorageManager).
                SERVICE_ARTIFACTS to SERVICE_ARTIFACTS.SERVICE.`in`(services),
                ARTIFACTS to ARTIFACTS.SERVICE.`in`(services),
                SERVICE_CONFIGURATIONS to SERVICE_CONFIGURATIONS.SERVICE.`in`(services),
                DOMAINS to DOMAINS.ID.`in`(domains),
                SERVICES to SERVICES.ID.`in`(services),
                CONNECT_DEVICES to CONNECT_DEVICES.ID.`in`(connectDevices),
                // what the machines reported of what they had installed, before the servers those
                // reports hang off
                SERVER_SYFT_REPORTS to SERVER_SYFT_REPORTS.SERVER.`in`(servers),
                SERVERS to SERVERS.ID.`in`(servers),
                // the window of an environment names it, so it goes before the environment
                MAINTENANCE_WINDOWS to MAINTENANCE_WINDOWS.ENVIRONMENT.`in`(environments),
                ENVIRONMENTS to ENVIRONMENTS.ID.`in`(environments),
                RESOURCE_GROUPS to RESOURCE_GROUPS.ID.`in`(resourceGroups),
                USERS to USERS.ID.`in`(users),
                TENANTS to TENANTS.ID.eq(id),
            )
        check(deletions.map { it.first } == PURGED) { "the purge does not delete the tables PURGED names, in that order" }
        deletions.forEach { (table, condition) -> dsl.deleteFrom(table).where(condition).execute() }

        return PurgeResult(entityIds = entityIds)
    }

    private fun <R : Record> ids(
        table: Table<R>,
        id: TableField<R, UUID?>,
        condition: Condition,
    ): List<UUID> =
        dsl
            .select(id)
            .from(table)
            .where(condition)
            .fetch(id)
            .filterNotNull()

    companion object {
        /** Reached from `tenants` over foreign keys; deleted in this order, leaves first. */
        val PURGED: List<Table<*>> =
            listOf(
                SECRETS,
                ACTIVITY_LOG,
                TAKEOUTS,
                DEPLOYMENT_INSTANCES,
                DEPLOYMENT_SECRETS,
                DEPLOYMENTS,
                SERVICE_ENVIRONMENT_SERVERS,
                SERVICE_ENVIRONMENTS,
                SERVICE_DOMAINS,
                SERVICE_LINKS,
                SERVICE_ARTIFACTS,
                ARTIFACTS,
                SERVICE_CONFIGURATIONS,
                DOMAINS,
                SERVICES,
                CONNECT_DEVICES,
                SERVER_SYFT_REPORTS,
                SERVERS,
                MAINTENANCE_WINDOWS,
                ENVIRONMENTS,
                RESOURCE_GROUPS,
                USERS,
                TENANTS,
            )

        /** Hold a tenant's rows by a bare uuid or a resource id, so no foreign key leads here. */
        val PURGED_WITHOUT_KEY: List<Table<*>> = listOf(ENTITY_STATUS, ENTITY_HEALTH, ANSIBLE_EVENTS)

        /** The platform's own, never a tenant's. */
        val GLOBAL: List<Table<*>> = listOf(PROVIDERS, SERVER_TYPES, SHEDLOCK)
    }
}
