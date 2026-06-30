package de.solidblocks.cloud.model

import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.UserId
import de.solidblocks.cloud.model.entities.UserName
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
    @Transactional
    fun create(
        name: String,
        keycloakSub: String,
        tenant: TenantId,
    ): User {
        EntityName.requireValid(name)

        val id = UserId(newId())

        dsl
            .insertInto(USERS)
            .columns(USERS.ID, USERS.NAME, USERS.KEYCLOAK_SUB, USERS.TENANT)
            .values(id.uuid, name, keycloakSub, tenant.uuid)
            .execute()

        return User(id, UserName(name), keycloakSub, tenant)
    }

    /** Existence checks used before permissions are established (registration, seeding, auth). */
    fun hasUser(name: String): Boolean = dsl.fetchExists(USERS, USERS.NAME.eq(name))

    fun hasUserBySub(keycloakSub: String): Boolean = dsl.fetchExists(USERS, USERS.KEYCLOAK_SUB.eq(keycloakSub))

    fun getUser(name: String): User? =
        dsl
            .selectFrom(USERS)
            .where(USERS.NAME.eq(name))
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
        showDeleted: Boolean,
    ): List<User> =
        dsl
            .select(USERS.ID, USERS.NAME, USERS.KEYCLOAK_SUB, USERS.TENANT)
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
        showDeleted: Boolean,
    ) = list(permissions, USERS.NAME.eq(name.name), showDeleted = showDeleted).singleByName(name)

    private fun Record.toUser() =
        User(
            id = UserId(get(USERS.ID)!!),
            name = UserName(get(USERS.NAME)!!),
            keycloakSub = get(USERS.KEYCLOAK_SUB)!!,
            tenant = TenantId(get(USERS.TENANT)!!),
        )
}
