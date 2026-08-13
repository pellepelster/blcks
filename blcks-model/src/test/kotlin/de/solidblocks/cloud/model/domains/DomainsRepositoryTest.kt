package de.solidblocks.cloud.model.domains

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.entities.DomainName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.tenantPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class DomainsRepositoryTest
    @Autowired
    constructor(
        private val repository: DomainsRepository,
    ) {
        @Test
        fun `create persists a domain retrievable by id and by name`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val created = repository.create(tenant.id, "example.com", adminPermissions())

            created.id.uuid.version() shouldBe 7
            created.name shouldBe DomainName("example.com")
            created.tenant shouldBe tenant.id

            repository.get(created.id, adminPermissions()).shouldNotBeNull()
            repository.get(DomainName("example.com"), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `create rejects names that are not rfc conformant domains`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            listOf(
                "example",
                "Example.com",
                "-example.com",
                "example-.com",
                "exa_mple.com",
                "example..com",
                ".example.com",
                "example.com.",
                "${"a".repeat(64)}.com",
                "${"${"a".repeat(61)}.".repeat(5)}com",
            ).forEach { name ->
                shouldThrow<IllegalArgumentException> {
                    repository.create(tenant.id, name, adminPermissions())
                }
            }
        }

        @Test
        fun `create rejects a name already claimed by another tenant`(modelTestbed: ModelTestbed) {
            val tenant1 = modelTestbed.tenantFixture().tenant
            val tenant2 = modelTestbed.tenantFixture().tenant

            repository.create(tenant1.id, "example.com", adminPermissions())

            shouldThrow<DataIntegrityViolationException> {
                repository.create(tenant2.id, "example.com", adminPermissions())
            }
        }

        @Test
        fun `list scoped by tenant permissions only returns that tenants domains`(modelTestbed: ModelTestbed) {
            val tenant1 = modelTestbed.tenantFixture().tenant
            val tenant2 = modelTestbed.tenantFixture().tenant

            repository.create(tenant1.id, "one.example.com", adminPermissions())
            repository.create(tenant2.id, "two.example.com", adminPermissions())

            repository.list(adminPermissions()) shouldHaveSize 2

            val tenant1Domains = repository.list(tenant1.id, tenantPermissions(tenant1.name))
            tenant1Domains shouldHaveSize 1
            tenant1Domains.single().name shouldBe DomainName("one.example.com")

            repository.get(DomainName("two.example.com"), tenantPermissions(tenant1.name)).shouldBeNull()
        }

        @Test
        fun `existsAnywhere sees names of all tenants regardless of permissions`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            repository.existsAnywhere(DomainName("example.com")) shouldBe false
            repository.create(tenant.id, "example.com", adminPermissions())
            repository.existsAnywhere(DomainName("example.com")) shouldBe true
        }
    }
