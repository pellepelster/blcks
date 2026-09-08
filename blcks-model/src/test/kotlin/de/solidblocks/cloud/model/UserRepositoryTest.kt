package de.solidblocks.cloud.model

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.UserName
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DuplicateKeyException
import java.time.Instant

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class UserRepositoryTest
    @Autowired
    constructor(
        private val repository: UserRepository,
    ) {
        @Test
        fun `create persists the user linked to its tenant`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant.id
            val before = Instant.now().minusSeconds(60)

            val created = repository.create("alice", "sub-alice", tenant)

            created.id.uuid.version() shouldBe 7
            created.name shouldBe UserName("alice")
            created.keycloakSub shouldBe "sub-alice"
            created.tenant shouldBe tenant
            created.created shouldBeGreaterThan before
            repository.getUser(tenant, "alice") shouldBe created
            repository.getBySub("sub-alice") shouldBe created
        }

        @Test
        fun `getUser returns the persisted user`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant.id
            val created = repository.create("alice", "sub-alice", tenant)

            repository.getUser(tenant, "alice") shouldBe created
        }

        @Test
        fun `getUser is null when the user does not exist`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant.id

            repository.getUser(tenant, "nobody").shouldBeNull()
        }

        @Test
        fun `users with the same name in different tenants resolve per tenant`(modelTestbed: ModelTestbed) {
            val tenantA = modelTestbed.tenantFixture().tenant.id
            val tenantB = modelTestbed.tenantFixture().tenant.id
            val tenantC = modelTestbed.tenantFixture().tenant.id

            val userA = repository.create("alice", "sub-a", tenantA)
            repository.create("alice", "sub-b", tenantB)

            repository.getUser(tenantA, "alice") shouldBe userA
            repository.getUser(tenantA, "alice")?.tenant shouldBe tenantA
            repository.getUser(tenantB, "alice")?.tenant shouldBe tenantB
            repository.getUser(tenantC, "alice").shouldBeNull()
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
        fun `getBySub returns the user`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant.id
            val created = repository.create("alice", "sub-alice", tenant)

            repository.getBySub("sub-alice") shouldBe created
            repository.getBySub("nobody").shouldBeNull()
        }

        @Test
        fun `list returns the persisted users ordered by name`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant.id
            repository.create("bob", "sub-bob", tenant)
            repository.create("alice", "sub-alice", tenant)

            repository.list(adminPermissions()).map { it.name } shouldBe listOf(UserName("alice"), UserName("bob"))
        }

        @Test
        fun `get by id and by name returns the persisted user`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant.id
            val created = repository.create("alice", "sub-alice", tenant)

            repository.get(created.id, adminPermissions()) shouldBe created
            repository.get(UserName("alice"), adminPermissions())?.id shouldBe created.id
            repository.get(UserName("nobody"), adminPermissions()).shouldBeNull()
        }

        @Test
        fun `a resource id is unique across users`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant.id
            val created = repository.create("alice", "sub-alice", tenant)

            shouldThrow<DuplicateKeyException> {
                repository.create("bob", "sub-bob", tenant, resourceId = created.resourceId)
            }
        }
    }
