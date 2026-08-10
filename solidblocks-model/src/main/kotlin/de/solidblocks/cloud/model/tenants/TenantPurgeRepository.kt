package de.solidblocks.cloud.model.tenants

import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.CONFIGURATION_VALUES
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.db.tables.references.ENTITY_HEALTH
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SECRETS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
import de.solidblocks.cloud.model.entities.TenantId
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Deletes every row belonging to a tenant in one transaction. Owned exclusively
 * by the admin wipe (`TenantsService.delete`): it deliberately bypasses the
 * per-entity services and their invariants (e.g. deployed services refusing
 * deletion) because the whole graph goes at once.
 */
@Repository
class TenantPurgeRepository(
    private val dsl: DSLContext,
) {
    /** A service that was purged, for cleanups keyed by name (e.g. page bucket data). */
    data class PurgedService(
        val name: String,
        val type: String,
    )

    data class PurgeResult(
        /** Every deleted entity's uuid, for cleanups keyed by id (quartz jobs). */
        val entityIds: List<UUID>,
        val services: List<PurgedService>,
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
        val services =
            dsl
                .select(SERVICES.ID, SERVICES.NAME, SERVICES.TYPE)
                .from(SERVICES)
                .where(SERVICES.RESOURCE_GROUP.`in`(resourceGroups))
                .fetch()
        val serviceIds = services.mapNotNull { it.get(SERVICES.ID) }
        val deployments =
            dsl
                .select(DEPLOYMENTS.ID)
                .from(DEPLOYMENTS)
                .where(DEPLOYMENTS.SERVICE.`in`(serviceIds).or(DEPLOYMENTS.ENVIRONMENT.`in`(environments)))
                .fetch(DEPLOYMENTS.ID)
                .filterNotNull()
        val domains =
            dsl
                .select(DOMAINS.ID)
                .from(DOMAINS)
                .where(DOMAINS.TENANT.eq(tenant.uuid))
                .fetch(DOMAINS.ID)
                .filterNotNull()

        val entityIds =
            listOf(tenant.uuid) + users + resourceGroups + environments + servers + serviceIds + deployments + domains

        // satellites referencing entities by plain uuid, without foreign keys
        dsl.deleteFrom(ENTITY_STATUS).where(ENTITY_STATUS.ENTITY.`in`(entityIds)).execute()
        dsl.deleteFrom(ENTITY_HEALTH).where(ENTITY_HEALTH.ENTITY.`in`(entityIds)).execute()
        dsl.deleteFrom(CONFIGURATION_VALUES).where(CONFIGURATION_VALUES.ENTITY.`in`(entityIds)).execute()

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
                    .or(SECRETS.SERVICE.`in`(serviceIds)),
            ).execute()

        // leaves before their referenced rows; domains only soft-reference services
        // (SET NULL), but they belong to the tenant and go too
        dsl.deleteFrom(DEPLOYMENTS).where(DEPLOYMENTS.ID.`in`(deployments)).execute()
        dsl.deleteFrom(DOMAINS).where(DOMAINS.ID.`in`(domains)).execute()
        dsl.deleteFrom(SERVICES).where(SERVICES.ID.`in`(serviceIds)).execute()
        dsl.deleteFrom(SERVERS).where(SERVERS.ID.`in`(servers)).execute()
        dsl.deleteFrom(ENVIRONMENTS).where(ENVIRONMENTS.ID.`in`(environments)).execute()
        dsl.deleteFrom(RESOURCE_GROUPS).where(RESOURCE_GROUPS.ID.`in`(resourceGroups)).execute()
        dsl.deleteFrom(USERS).where(USERS.ID.`in`(users)).execute()
        dsl.deleteFrom(TENANTS).where(TENANTS.ID.eq(tenant.uuid)).execute()

        return PurgeResult(
            entityIds = entityIds,
            services =
                services.map {
                    PurgedService(name = it.get(SERVICES.NAME)!!, type = it.get(SERVICES.TYPE)!!)
                },
        )
    }
}
