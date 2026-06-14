package de.solidblocks.model

import de.solidblocks.model.jooq.Tables.USERS
import de.solidblocks.model.jooq.tables.records.UsersRecord
import org.jooq.DSLContext

class UserRepository(
    private val dsl: DSLContext,
) {
    fun hasUser(name: String): Boolean = dsl.fetchExists(USERS, USERS.NAME.eq(name))

    fun hasUserBySub(keycloakSub: String): Boolean = dsl.fetchExists(USERS, USERS.KEYCLOAK_SUB.eq(keycloakSub))

    fun addUser(
        name: String,
        keycloakSub: String,
    ): User =
        dsl
            .insertInto(USERS)
            .set(USERS.NAME, name)
            .set(USERS.KEYCLOAK_SUB, keycloakSub)
            .returning(USERS.ID, USERS.NAME, USERS.KEYCLOAK_SUB)
            .fetchOne()!!
            .toUser()

    fun getUser(name: String): User? =
        dsl
            .selectFrom(USERS)
            .where(USERS.NAME.eq(name))
            .fetchOne()
            ?.toUser()

    private fun UsersRecord.toUser() = User(id, name, keycloakSub)
}
