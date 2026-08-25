package de.solidblocks.cloud.model.domains

import de.solidblocks.base.entities.DomainName
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.tenantPermissions
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.TenantStatus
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
        private val entityStatusRepository: EntityStatusRepository,
    ) {
        @Test
        fun `create persists a domain retrievable by id and by name`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val created = repository.create(tenant.id, "example.com", adminPermissions())

            created.id.uuid.version() shouldBe 7
            created.name shouldBe DomainName("example.com")
            created.tenant.id shouldBe tenant.id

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

        @Test
        fun `a domain reads back the status that was written for it`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = repository.create(tenant.id, "example.com", adminPermissions())

            repository.get(domain.id, adminPermissions())!!.status.status shouldBe DomainStatus.unknown

            entityStatusRepository.updateStatus(domain.id, DomainStatus.ok)

            repository.get(domain.id, adminPermissions())!!.status.status shouldBe DomainStatus.ok
        }

        @Test
        fun `a status from another entity's vocabulary reads back as unknown`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = repository.create(tenant.id, "example.com", adminPermissions())

            // Only reachable by writing past the HasEntityStatus binding, as a rename across a
            // deploy would: the row must degrade rather than take the whole list query down.
            entityStatusRepository.updateStatus(domain.id, TenantStatus.pending)

            repository.get(domain.id, adminPermissions())!!.status.status shouldBe DomainStatus.unknown
        }

        @Test
        fun `assignService connects a domain to a service of its own tenant`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val domain = repository.create(fixture.tenant.id, "example.com", adminPermissions())

            repository.assignService(domain.id, fixture.service.id, adminPermissions())!!.service shouldBe fixture.service.id
            repository.list(fixture.service.id, adminPermissions()).map { it.id } shouldBe listOf(domain.id)

            repository.assignService(domain.id, null, adminPermissions())!!.service.shouldBeNull()
        }

        @Test
        fun `assignService refuses a service of another tenant`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val other = modelTestbed.tenantFixture()
            val domain = repository.create(other.tenant.id, "example.com", adminPermissions())

            shouldThrow<IllegalStateException> {
                repository.assignService(domain.id, fixture.service.id, adminPermissions())
            }

            // the check says why; the composite foreign key holds even for a direct write
            shouldThrow<DataIntegrityViolationException> {
                modelTestbed.dsl
                    .update(DOMAINS)
                    .set(DOMAINS.SERVICE, fixture.service.id.uuid)
                    .where(DOMAINS.ID.eq(domain.id.uuid))
                    .execute()
            }

            repository.get(domain.id, adminPermissions())!!.service.shouldBeNull()
        }
    }
