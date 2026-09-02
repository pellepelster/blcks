package de.solidblocks.cloud.model.tenants

import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.ARTIFACTS
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.db.tables.references.ENTITY_HEALTH
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SECRETS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ARTIFACTS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_CONFIGURATIONS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_DOMAINS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINKS
import de.solidblocks.cloud.model.db.tables.references.TAKEOUTS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Deletes every row belonging to a tenant in one transaction. Owned exclusively
 * by the admin wipe (`TenantService.delete`): it deliberately bypasses the
 * per-entity services and their invariants (e.g. deployed services refusing
 * deletion) because the whole graph goes at once.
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
        val users =
            dsl
                .select(USERS.ID)
                .from(USERS)
                .where(USERS.TENANT.eq(tenant.uuid))
                .fetch(USERS.ID)
                .filterNotNull()
        val resourceGroups =
            dsl
                .select(RESOURCE_GROUPS.ID)
                .from(RESOURCE_GROUPS)
                .where(RESOURCE_GROUPS.TENANT.eq(tenant.uuid))
                .fetch(RESOURCE_GROUPS.ID)
                .filterNotNull()
        val environments =
            dsl
                .select(ENVIRONMENTS.ID)
                .from(ENVIRONMENTS)
                .where(ENVIRONMENTS.TENANT.eq(tenant.uuid))
                .fetch(ENVIRONMENTS.ID)
                .filterNotNull()
        val servers =
            dsl
                .select(SERVERS.ID)
                .from(SERVERS)
                .where(SERVERS.TENANT.eq(tenant.uuid))
                .fetch(SERVERS.ID)
                .filterNotNull()
        val serviceIds =
            dsl
                .select(SERVICES.ID)
                .from(SERVICES)
                .where(SERVICES.RESOURCE_GROUP.`in`(resourceGroups))
                .fetch(SERVICES.ID)
                .filterNotNull()
        val deployments =
            dsl
                .select(DEPLOYMENTS.ID)
                .from(DEPLOYMENTS)
                .where(DEPLOYMENTS.SERVICE.`in`(serviceIds).or(DEPLOYMENTS.ENVIRONMENT.`in`(environments)))
                .fetch(DEPLOYMENTS.ID)
                .filterNotNull()
        val serviceEnvironments =
            dsl
                .select(SERVICE_ENVIRONMENTS.ID)
                .from(SERVICE_ENVIRONMENTS)
                .where(SERVICE_ENVIRONMENTS.TENANT.eq(tenant.uuid))
                .fetch(SERVICE_ENVIRONMENTS.ID)
                .filterNotNull()
        val domains =
            dsl
                .select(DOMAINS.ID)
                .from(DOMAINS)
                .where(DOMAINS.TENANT.eq(tenant.uuid))
                .fetch(DOMAINS.ID)
                .filterNotNull()

        // A takeout carries its status in entity_status like any other entity, so its rows go
        // with the tenant rather than waiting for the next boot to be swept.
        val takeouts =
            dsl
                .select(TAKEOUTS.ID)
                .from(TAKEOUTS)
                .where(TAKEOUTS.DEPLOYMENT.`in`(deployments))
                .fetch(TAKEOUTS.ID)
                .filterNotNull()

        val entityIds =
            listOf(tenant.uuid) + users + resourceGroups + environments + servers + serviceIds + deployments +
                serviceEnvironments + domains + takeouts

        // satellites referencing entities by plain uuid, without foreign keys
        dsl.deleteFrom(ENTITY_STATUS).where(ENTITY_STATUS.ENTITY.`in`(entityIds)).execute()
        dsl.deleteFrom(ENTITY_HEALTH).where(ENTITY_HEALTH.ENTITY.`in`(entityIds)).execute()

        // log lines may reference any of the deleted entities (or a user as actor)
        dsl
            .deleteFrom(ACTIVITY_LOG)
            .where(
                ACTIVITY_LOG.TENANT
                    .eq(tenant.uuid)
                    .or(ACTIVITY_LOG.RESOURCE_GROUP.`in`(resourceGroups))
                    .or(ACTIVITY_LOG.ENVIRONMENT.`in`(environments))
                    .or(ACTIVITY_LOG.SERVICE.`in`(serviceIds))
                    .or(ACTIVITY_LOG.DEPLOYMENT.`in`(deployments))
                    .or(ACTIVITY_LOG.SERVER.`in`(servers))
                    .or(ACTIVITY_LOG.ACTOR.`in`(users)),
            ).execute()

        dsl
            .deleteFrom(SECRETS)
            .where(
                SECRETS.ENVIRONMENT
                    .`in`(environments)
                    .or(SECRETS.SERVER.`in`(servers))
                    .or(SECRETS.SERVICE.`in`(serviceIds))
                    .or(SECRETS.SERVICE_ENVIRONMENT.`in`(serviceEnvironments)),
            ).execute()

        // leaves before their referenced rows; domains only soft-reference services
        // (SET NULL), but they belong to the tenant and go too
        // takeouts reference deployments, so they go first or the delete below fails
        dsl.deleteFrom(TAKEOUTS).where(TAKEOUTS.DEPLOYMENT.`in`(deployments)).execute()
        dsl.deleteFrom(DEPLOYMENTS).where(DEPLOYMENTS.ID.`in`(deployments)).execute()
        // after the secrets scoped to them, before the services, environments and servers they name
        dsl.deleteFrom(SERVICE_ENVIRONMENTS).where(SERVICE_ENVIRONMENTS.ID.`in`(serviceEnvironments)).execute()
        // the links before the artifacts and configurations they reference; the artifacts and
        // configurations after the deployments that reference them, before the services that own
        // them. The blobs themselves go with the tenant's storage directory (see
        // TenantStorageManager).
        dsl.deleteFrom(SERVICE_DOMAINS).where(SERVICE_DOMAINS.DOMAIN.`in`(domains)).execute()
        dsl.deleteFrom(SERVICE_LINKS).where(SERVICE_LINKS.SERVICE.`in`(serviceIds)).execute()
        dsl.deleteFrom(SERVICE_ARTIFACTS).where(SERVICE_ARTIFACTS.SERVICE.`in`(serviceIds)).execute()
        dsl.deleteFrom(ARTIFACTS).where(ARTIFACTS.SERVICE.`in`(serviceIds)).execute()
        dsl.deleteFrom(SERVICE_CONFIGURATIONS).where(SERVICE_CONFIGURATIONS.SERVICE.`in`(serviceIds)).execute()
        dsl.deleteFrom(DOMAINS).where(DOMAINS.ID.`in`(domains)).execute()
        dsl.deleteFrom(SERVICES).where(SERVICES.ID.`in`(serviceIds)).execute()
        dsl.deleteFrom(SERVERS).where(SERVERS.ID.`in`(servers)).execute()
        dsl.deleteFrom(ENVIRONMENTS).where(ENVIRONMENTS.ID.`in`(environments)).execute()
        dsl.deleteFrom(RESOURCE_GROUPS).where(RESOURCE_GROUPS.ID.`in`(resourceGroups)).execute()
        dsl.deleteFrom(USERS).where(USERS.ID.`in`(users)).execute()
        dsl.deleteFrom(TENANTS).where(TENANTS.ID.eq(tenant.uuid)).execute()

        return PurgeResult(entityIds = entityIds)
    }
}
