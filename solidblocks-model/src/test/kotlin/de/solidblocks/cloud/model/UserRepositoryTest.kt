package de.solidblocks.cloud.model

import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.UserName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class UserRepositoryTest
    @Autowired
    constructor(
        private val repository: UserRepository,
        private val dsl: DSLContext,
    ) : ModelRepositoryTest(dsl) {
        /** Inserts a tenant row directly so a user can link to it (the FK requires an existing tenant). */
        private fun insertTenant(): TenantId {
            val id = newId()
            dsl
                .insertInto(TENANTS)
                .columns(TENANTS.ID, TENANTS.RESOURCE_ID, TENANTS.NAME, TENANTS.CREATED)
                .values(id, newResourceId(), "t-" + id.toString().replace("-", "").take(20), modelNow())
                .execute()
            return TenantId(id)
        }

        @Test
        fun `hasUser is false when the user does not exist`() {
            repository.hasUser("alice") shouldBe false
        }

        @Test
        fun `create persists the user linked to its tenant`() {
            val tenant = insertTenant()

            val created = repository.create("alice", "sub-alice", tenant)

            created.id.uuid.version() shouldBe 7
            created.name shouldBe UserName("alice")
            created.keycloakSub shouldBe "sub-alice"
            created.tenant shouldBe tenant
            repository.hasUser("alice") shouldBe true
            repository.hasUserBySub("sub-alice") shouldBe true
        }

        @Test
        fun `getUser returns the persisted user`() {
            val tenant = insertTenant()
            val created = repository.create("alice", "sub-alice", tenant)

            repository.getUser("alice") shouldBe created
        }

        @Test
        fun `getUser is null when the user does not exist`() {
            repository.getUser("nobody").shouldBeNull()
        }

        @Test
        fun `create rejects a name that could forge an srn permission`() {
            shouldThrow<IllegalArgumentException> {
                repository.create("*", "sub", TenantId(newId()))
            }
            shouldThrow<IllegalArgumentException> {
                repository.create("acme:globex", "sub", TenantId(newId()))
            }
        }

        @Test
        fun `getBySub returns the user`() {
            val tenant = insertTenant()
            val created = repository.create("alice", "sub-alice", tenant)

            repository.getBySub("sub-alice") shouldBe created
            repository.getBySub("nobody").shouldBeNull()
        }

        @Test
        fun `list returns the persisted users ordered by name`() {
            val tenant = insertTenant()
            repository.create("bob", "sub-bob", tenant)
            repository.create("alice", "sub-alice", tenant)

            repository.list(adminPermissions()).map { it.name } shouldBe listOf(UserName("alice"), UserName("bob"))
        }

        @Test
        fun `get by id and by name returns the persisted user`() {
            val tenant = insertTenant()
            val created = repository.create("alice", "sub-alice", tenant)

            repository.get(created.id, adminPermissions()) shouldBe created
            repository.get(UserName("alice"), adminPermissions())?.id shouldBe created.id
            repository.get(UserName("nobody"), adminPermissions()).shouldBeNull()
        }
    }
