package de.solidblocks.cloud.model

import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.UserId
import de.solidblocks.cloud.model.entities.UserName
import de.solidblocks.cloud.model.entities.UserResourceId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.Record
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class UserRepository(
    dsl: DSLContext,
) : BaseNamedRepository<User, UserId, UserName>(dsl) {
    /**
     * Unlike the other repositories this returns the row it just wrote rather than re-reading it
     * through a permission-scoped `get`: users are created before any permissions exist for the
     * tenant they belong to (registration, seeding), so there is nothing to scope the read by.
     */
    @Transactional
    fun create(
        name: String,
        keycloakSub: String,
        tenant: TenantId,
        resourceId: UserResourceId = UserResourceId(newResourceId()),
    ): User {
        EntityName.requireValid(name)

        val id = UserId(newId())
        val now = modelNow()

        dsl
            .insertInto(USERS)
            .columns(USERS.ID, USERS.RESOURCE_ID, USERS.NAME, USERS.KEYCLOAK_SUB, USERS.CREATED, USERS.TENANT)
            .values(id.uuid, resourceId.id, name, keycloakSub, now, tenant.uuid)
            .execute()

        return User(id, UserName(name), resourceId, keycloakSub, tenant, now.toInstant())
    }

    /**
     * Lookup used before permissions are established (registration, seeding, auth). Names are
     * only unique per tenant (idx_users_tenant_name), so it is scoped by tenant.
     */
    fun getUser(
        tenant: TenantId,
        name: String,
    ): User? =
        dsl
            .selectFrom(USERS)
            .where(USERS.TENANT.eq(tenant.uuid).and(USERS.NAME.eq(name)))
            .fetchOne()
            ?.toUser()

    /** Resolves a user by its keycloak subject; used to attribute actions to the acting user. */
    fun getBySub(keycloakSub: String): User? =
        dsl
            .selectFrom(USERS)
            .where(USERS.KEYCLOAK_SUB.eq(keycloakSub))
            .fetchOne()
            ?.toUser()

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ): List<User> =
        dsl
            .select(USERS.ID, USERS.RESOURCE_ID, USERS.NAME, USERS.KEYCLOAK_SUB, USERS.CREATED, USERS.TENANT)
            .from(USERS)
            .join(TENANTS)
            .on(USERS.TENANT.eq(TENANTS.ID))
            .where(
                DSL
                    .noCondition()
                    .and(filter)
                    .and(createPermissionConditions(permissions.permissions, tenants = TENANTS)),
            ).orderBy(USERS.NAME.asc())
            .apply { limit?.let { this.limit(it) } }
            .fetch()
            .map { it.toUser() }

    override fun get(
        id: UserId,
        permissions: ResourcePermissions,
    ) = list(permissions, USERS.ID.eq(id.uuid)).singleOrNull()

    override fun get(
        name: UserName,
        permissions: ResourcePermissions,
    ) = list(permissions, USERS.NAME.eq(name.name)).singleByName(name)

    private fun Record.toUser() =
        User(
            id = UserId(get(USERS.ID)!!),
            name = UserName(get(USERS.NAME)!!),
            resourceId = UserResourceId(get(USERS.RESOURCE_ID)!!),
            keycloakSub = get(USERS.KEYCLOAK_SUB)!!,
            tenant = TenantId(get(USERS.TENANT)!!),
            created = get(USERS.CREATED)!!.toInstant(),
        )
}
