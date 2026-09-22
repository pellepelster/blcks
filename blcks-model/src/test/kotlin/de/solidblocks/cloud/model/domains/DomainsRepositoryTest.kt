package de.solidblocks.cloud.model.domains

import de.solidblocks.base.entities.DomainName
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.SERVICE_DOMAINS
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.extension.created
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.tenantPermissions
import de.solidblocks.cloud.model.services.ServiceDeleteResult
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.TenantStatus
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldHaveLength
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.DuplicateKeyException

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

            val created = repository.create(tenant.id, "example.com", adminPermissions()).shouldNotBeNull()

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
        fun `create registers a pending domain with a token of its own`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val created = repository.create(tenant.id, "example.com", adminPermissions()).shouldNotBeNull()

            created.verified.shouldBeNull()
            created.isVerified shouldBe false
            created.verificationToken shouldHaveLength 32
            // one token per domain, whatever the name
            repository.create(tenant.id, "other.example.com", adminPermissions())!!.verificationToken shouldNotBe
                created.verificationToken
        }

        @Test
        fun `create lets another tenant register a name that is only pending`(modelTestbed: ModelTestbed) {
            val tenant1 = modelTestbed.tenantFixture().tenant
            val tenant2 = modelTestbed.tenantFixture().tenant

            repository.create(tenant1.id, "example.com", adminPermissions()).shouldNotBeNull()

            // a pending row is no claim: whoever proves the name first gets it
            repository.create(tenant2.id, "example.com", adminPermissions()).shouldNotBeNull()
            repository.list(adminPermissions()) shouldHaveSize 2
        }

        @Test
        fun `create rejects a name the tenant already holds`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            repository.create(tenant.id, "example.com", adminPermissions()).shouldNotBeNull()

            // idx_domains_name_tenant is what decides, and it is only consulted on the insert, so
            // this is the same answer a request gets that read the name as free a moment earlier
            repository.create(tenant.id, "example.com", adminPermissions()).shouldBeNull()

            // and nothing of the losing create is left behind
            repository.list(tenant.id, adminPermissions()) shouldHaveSize 1
        }

        @Test
        fun `verify sets the time once and leaves a verified domain as it is`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = repository.create(tenant.id, "example.com", adminPermissions()).shouldNotBeNull()

            val verified = repository.verify(domain.id, adminPermissions()).shouldNotBeNull()
            verified.isVerified shouldBe true
            verified.updated shouldBe verified.verified

            repository.verify(domain.id, adminPermissions())!!.verified shouldBe verified.verified
        }

        @Test
        fun `verify answers null for a domain outside the permissions`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val other = modelTestbed.tenantFixture().tenant
            val domain = repository.create(tenant.id, "example.com", adminPermissions()).shouldNotBeNull()

            repository.verify(domain.id, tenantPermissions(other.name)).shouldBeNull()

            repository.get(domain.id, adminPermissions())!!.isVerified shouldBe false
        }

        @Test
        fun `verify is refused for a name another tenant verified first`(modelTestbed: ModelTestbed) {
            val tenant1 = modelTestbed.tenantFixture().tenant
            val tenant2 = modelTestbed.tenantFixture().tenant
            val first = repository.create(tenant1.id, "example.com", adminPermissions()).shouldNotBeNull()
            val second = repository.create(tenant2.id, "example.com", adminPermissions()).shouldNotBeNull()
            repository.verify(first.id, adminPermissions())

            // idx_domains_name_verified is the arbiter, so the second proof loses whatever it read
            shouldThrow<DuplicateKeyException> {
                repository.verify(second.id, adminPermissions())
            }

            repository.get(second.id, adminPermissions())!!.isVerified shouldBe false
        }

        @Test
        fun `get by name prefers the verified row over pending ones`(modelTestbed: ModelTestbed) {
            val tenant1 = modelTestbed.tenantFixture().tenant
            val tenant2 = modelTestbed.tenantFixture().tenant
            val pending = repository.create(tenant1.id, "example.com", adminPermissions()).shouldNotBeNull()
            val verified = repository.create(tenant2.id, "example.com", adminPermissions()).shouldNotBeNull()

            // two pending rows are ambiguous across tenants, and one within a tenant
            repository.get(DomainName("example.com"), adminPermissions()).shouldBeNull()
            repository.get(DomainName("example.com"), tenantPermissions(tenant1.name))?.id shouldBe pending.id

            repository.verify(verified.id, adminPermissions())

            repository.get(DomainName("example.com"), adminPermissions())?.id shouldBe verified.id
        }

        @Test
        fun `a resource id is unique across domains`(modelTestbed: ModelTestbed) {
            val tenant1 = modelTestbed.tenantFixture().tenant
            val tenant2 = modelTestbed.tenantFixture().tenant

            val created = repository.create(tenant1.id, "one.example.com", adminPermissions()).shouldNotBeNull()

            shouldThrow<DuplicateKeyException> {
                repository.create(tenant2.id, "two.example.com", adminPermissions(), resourceId = created.resourceId)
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
        fun `isVerifiedElsewhere sees only verified names of other tenants`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val other = modelTestbed.tenantFixture().tenant
            val name = DomainName("example.com")

            repository.isVerifiedElsewhere(name, other.id) shouldBe false
            val domain = repository.create(tenant.id, "example.com", adminPermissions()).shouldNotBeNull()
            // pending is not a claim
            repository.isVerifiedElsewhere(name, other.id) shouldBe false

            repository.verify(domain.id, adminPermissions())

            repository.isVerifiedElsewhere(name, other.id) shouldBe true
            // the tenant's own claim is not "elsewhere"
            repository.isVerifiedElsewhere(name, tenant.id) shouldBe false
        }

        @Test
        fun `a domain reads back the status that was written for it`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = repository.create(tenant.id, "example.com", adminPermissions()).shouldNotBeNull()

            repository.get(domain.id, adminPermissions())!!.status.status shouldBe DomainStatus.unknown

            entityStatusRepository.updateStatus(domain.id, DomainStatus.idle)

            repository.get(domain.id, adminPermissions())!!.status.status shouldBe DomainStatus.idle
        }

        @Test
        fun `a status from another entity's vocabulary reads back as unknown`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = repository.create(tenant.id, "example.com", adminPermissions()).shouldNotBeNull()

            // Only reachable by writing past the HasEntityStatus binding, as a rename across a
            // deploy would: the row must degrade rather than take the whole list query down.
            entityStatusRepository.updateStatus(domain.id, TenantStatus.pending)

            repository.get(domain.id, adminPermissions())!!.status.status shouldBe DomainStatus.unknown
        }

        @Test
        fun `delete removes the domain and gives its name back`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val other = modelTestbed.tenantFixture().tenant
            val domain = repository.create(tenant.id, "example.com", adminPermissions()).shouldNotBeNull()
            repository.verify(domain.id, adminPermissions())

            repository.delete(domain.id, adminPermissions()) shouldBe DomainDeleteResult.Deleted

            repository.get(domain.id, adminPermissions()).shouldBeNull()
            repository.isVerifiedElsewhere(DomainName("example.com"), other.id) shouldBe false
            // the point of the hard delete: the name is claimable again, by anyone
            val reclaimed = repository.create(other.id, "example.com", adminPermissions()).shouldNotBeNull()
            repository.verify(reclaimed.id, adminPermissions())!!.isVerified shouldBe true
        }

        @Test
        fun `delete takes the status and health rows with it`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = repository.create(tenant.id, "example.com", adminPermissions()).shouldNotBeNull()
            entityStatusRepository.updateStatus(domain.id, DomainStatus.idle)

            repository.delete(domain.id, adminPermissions()) shouldBe DomainDeleteResult.Deleted

            // no foreign key reaches these, so only the delete itself can remove them
            entityStatusRepository.latest(domain.id.uuid).shouldBeNull()
        }

        @Test
        fun `delete refuses a domain a service serves and names the assignment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val domain = repository.create(fixture.tenant.id, "example.com", adminPermissions()).shouldNotBeNull()
            repository.assign(domain.id, fixture.service.id, fixture.environment.id, adminPermissions())

            val result = repository.delete(domain.id, adminPermissions())

            result.shouldBeInstanceOf<DomainDeleteResult.Assigned>()
            result.assignment.service.id shouldBe fixture.service.id
            result.assignment.environment.id shouldBe fixture.environment.id
            repository.get(domain.id, adminPermissions()).shouldNotBeNull()
        }

        @Test
        fun `delete accepts the domain once it is unassigned`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val domain = repository.create(fixture.tenant.id, "example.com", adminPermissions()).shouldNotBeNull()
            repository.assign(domain.id, fixture.service.id, fixture.environment.id, adminPermissions())
            repository.unassign(domain.id, adminPermissions())

            repository.delete(domain.id, adminPermissions()) shouldBe DomainDeleteResult.Deleted
        }

        @Test
        fun `delete answers not found for a domain outside the permissions`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val other = modelTestbed.tenantFixture().tenant
            val domain = repository.create(tenant.id, "example.com", adminPermissions()).shouldNotBeNull()

            repository.delete(domain.id, tenantPermissions(other.name)) shouldBe DomainDeleteResult.NotFound

            repository.get(domain.id, adminPermissions()).shouldNotBeNull()
        }

        @Test
        fun `assign serves a domain on a service and environment of its own tenant`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val domain = repository.create(fixture.tenant.id, "example.com", adminPermissions()).shouldNotBeNull()

            val assigned = repository.assign(domain.id, fixture.service.id, fixture.environment.id, adminPermissions())!!
            assigned.assignment
                .shouldNotBeNull()
                .service.id shouldBe fixture.service.id
            assigned.assignment
                .shouldNotBeNull()
                .environment.id shouldBe fixture.environment.id

            repository.list(fixture.service.id, adminPermissions()).map { it.id } shouldBe listOf(domain.id)
            repository.list(fixture.service.id, fixture.environment.id, adminPermissions()).map { it.id } shouldBe listOf(domain.id)

            repository.unassign(domain.id, adminPermissions())!!.assignment.shouldBeNull()
            repository.list(fixture.service.id, adminPermissions()).shouldHaveSize(0)
        }

        @Test
        fun `assign refuses a deleted service`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val domain = repository.create(fixture.tenant.id, "example.com", adminPermissions()).shouldNotBeNull()
            modelTestbed.servicesRepository.markDeleted(fixture.service.id, adminPermissions()) shouldBe ServiceDeleteResult.Deleted

            shouldThrow<IllegalStateException> {
                repository.assign(domain.id, fixture.service.id, fixture.environment.id, adminPermissions())
            }

            repository.get(domain.id, adminPermissions())!!.assignment.shouldBeNull()
        }

        @Test
        fun `assign replaces the assignment a domain already has`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val staging =
                modelTestbed.environmentsRepository
                    .create(
                        tenant = fixture.tenant.id,
                        name = "staging",
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()
            val domain = repository.create(fixture.tenant.id, "example.com", adminPermissions()).shouldNotBeNull()

            repository.assign(domain.id, fixture.service.id, fixture.environment.id, adminPermissions())
            val moved = repository.assign(domain.id, fixture.service.id, staging.id, adminPermissions())!!

            moved.assignment
                .shouldNotBeNull()
                .environment.id shouldBe staging.id
            repository.list(fixture.service.id, fixture.environment.id, adminPermissions()).shouldHaveSize(0)
            repository.list(fixture.service.id, staging.id, adminPermissions()).map { it.id } shouldBe listOf(domain.id)
        }

        @Test
        fun `assign refuses a service of another tenant`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val other = modelTestbed.tenantFixture()
            val domain = repository.create(other.tenant.id, "example.com", adminPermissions()).shouldNotBeNull()

            shouldThrow<IllegalStateException> {
                repository.assign(domain.id, fixture.service.id, other.environment.id, adminPermissions())
            }

            // the check says why; the composite foreign key holds even for a direct write
            shouldThrow<DataIntegrityViolationException> {
                modelTestbed.dsl
                    .insertInto(SERVICE_DOMAINS)
                    .columns(
                        SERVICE_DOMAINS.DOMAIN,
                        SERVICE_DOMAINS.SERVICE,
                        SERVICE_DOMAINS.ENVIRONMENT,
                        SERVICE_DOMAINS.TENANT,
                        SERVICE_DOMAINS.CREATED,
                    ).values(
                        domain.id.uuid,
                        fixture.service.id.uuid,
                        other.environment.id.uuid,
                        other.tenant.id.uuid,
                        modelNow(),
                    ).execute()
            }

            repository.get(domain.id, adminPermissions())!!.assignment.shouldBeNull()
        }

        @Test
        fun `assign refuses an environment of another tenant`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val other = modelTestbed.tenantFixture()
            val domain = repository.create(fixture.tenant.id, "example.com", adminPermissions()).shouldNotBeNull()

            shouldThrow<IllegalStateException> {
                repository.assign(domain.id, fixture.service.id, other.environment.id, adminPermissions())
            }

            repository.get(domain.id, adminPermissions())!!.assignment.shouldBeNull()
        }
    }
