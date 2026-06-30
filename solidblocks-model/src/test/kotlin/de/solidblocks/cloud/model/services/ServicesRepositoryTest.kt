package de.solidblocks.cloud.model.services

import de.solidblocks.cloud.model.ModelRepositoryTest
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityHealthStatus
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

private fun randomName() = "s-" + UUID.randomUUID().toString().replace("-", "")

class ServicesRepositoryTest
    @Autowired
    constructor(
        private val repository: ServicesRepository,
        private val resourceGroupsRepository: ResourceGroupsRepository,
        private val tenantsRepository: TenantsRepository,
        private val entityHealthRepository: EntityHealthRepository,
        private val entityStatusRepository: EntityStatusRepository,
        dsl: DSLContext,
    ) : ModelRepositoryTest(dsl) {
        @Test
        fun `get surfaces the latest health and status, defaulting to unknown`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val group = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val service = repository.create(group.id, randomName(), "docker", adminPermissions())

            repository.get(service.id, adminPermissions())!!.let {
                it.health.status shouldBe EntityHealthStatus.unknown
                it.status.status shouldBe EntityStatus.unknown
            }

            entityHealthRepository.updateStatus(service.id, EntityHealthStatus.unhealthy)
            entityStatusRepository.updateStatus(service.id, EntityStatus.error)

            repository.get(service.id, adminPermissions())!!.let {
                it.health.status shouldBe EntityHealthStatus.unhealthy
                it.status.status shouldBe EntityStatus.error
            }
        }

        @Test
        fun `create persists a service attached to its resource group`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val resourceGroup = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val name = randomName()

            val created = repository.create(resourceGroup.id, name, "docker", adminPermissions())

            created.name shouldBe ServiceName(name)
            created.type shouldBe "docker"
            created.resourceGroup.id shouldBe resourceGroup.id

            repository.get(created.id, adminPermissions())?.name shouldBe ServiceName(name)
            repository.get(ServiceName(name), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `list by resource group returns only that group's services`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val groupA = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val groupB = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())

            repository.create(groupA.id, randomName(), "docker", adminPermissions())
            repository.create(groupA.id, randomName(), "docker", adminPermissions())
            repository.create(groupB.id, randomName(), "docker", adminPermissions())

            repository.list(groupA.id, adminPermissions()) shouldHaveSize 2
            repository.list(groupB.id, adminPermissions()) shouldHaveSize 1
        }

        @Test
        fun `markDeleted hides the service`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val resourceGroup = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val service = repository.create(resourceGroup.id, randomName(), "docker", adminPermissions())

            repository.markDeleted(service.id, adminPermissions()) shouldBe true

            repository.get(service.id, adminPermissions()).shouldBeNull()
            repository.get(service.name, adminPermissions(), showDeleted = true).shouldNotBeNull()
        }

        @Test
        fun `tenant scoped permissions only expose that tenant's services`() {
            val acme = tenantsRepository.create("acme", adminPermissions())
            val globex = tenantsRepository.create("globex", adminPermissions())
            val acmeGroup = resourceGroupsRepository.create(acme.id, randomName(), adminPermissions())
            val globexGroup = resourceGroupsRepository.create(globex.id, randomName(), adminPermissions())
            repository.create(acmeGroup.id, randomName(), "docker", adminPermissions())
            repository.create(globexGroup.id, randomName(), "docker", adminPermissions())

            repository.list("srn:acme:*:*".parsePermissions()) shouldHaveSize 1
        }

        @Test
        fun `empty permissions grant no visibility`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val resourceGroup = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val service = repository.create(resourceGroup.id, randomName(), "docker", adminPermissions())

            repository.list(ResourcePermissions()) shouldHaveSize 0
            repository.get(service.id, ResourcePermissions()).shouldBeNull()
        }

        @Test
        fun `get by name is ambiguous across resource groups and must be scoped`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val groupA = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val groupB = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val shared = ServiceName("shared-service")
            repository.create(groupA.id, shared.name, "docker", adminPermissions())
            repository.create(groupB.id, shared.name, "docker", adminPermissions())

            shouldThrow<IllegalStateException> {
                repository.get(shared, adminPermissions())
            }
        }

        @Test
        fun `setLinks persists and replaces a service's links, exposed as references`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val group = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val a = repository.create(group.id, randomName(), "docker", adminPermissions())
            val b = repository.create(group.id, randomName(), "postgresql", adminPermissions())
            val c = repository.create(group.id, randomName(), "docker", adminPermissions())

            repository.setLinks(a.id, listOf(ServiceLink(b.id), ServiceLink(c.id)))

            val links = repository.get(a.id, adminPermissions())!!.links
            links.map { it.id }.toSet() shouldBe setOf(b.id, c.id)
            links.first { it.id == b.id }.type shouldBe "postgresql"
            repository.linkedServiceIds(a.id).toSet() shouldBe setOf(b.id, c.id)

            repository.setLinks(a.id, listOf(ServiceLink(b.id)))
            repository.get(a.id, adminPermissions())!!.links.map { it.id } shouldBe listOf(b.id)

            repository.setLinks(a.id, emptyList())
            repository.get(a.id, adminPermissions())!!.links shouldHaveSize 0
        }

        @Test
        fun `servicesLinkingTo returns the services that declare a link to the target`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val group = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val target = repository.create(group.id, randomName(), "postgresql", adminPermissions())
            val consumerA = repository.create(group.id, randomName(), "docker", adminPermissions())
            val consumerB = repository.create(group.id, randomName(), "docker", adminPermissions())
            val unrelated = repository.create(group.id, randomName(), "docker", adminPermissions())

            repository.setLinks(consumerA.id, listOf(ServiceLink(target.id)))
            repository.setLinks(consumerB.id, listOf(ServiceLink(target.id)))

            repository.servicesLinkingTo(target.id, adminPermissions()).map { it.id }.toSet() shouldBe
                setOf(consumerA.id, consumerB.id)
            repository.servicesLinkingTo(unrelated.id, adminPermissions()) shouldHaveSize 0
        }

        @Test
        fun `setLinks persists per-link imported variables with their aliases`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val group = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val a = repository.create(group.id, randomName(), "docker", adminPermissions())
            val b = repository.create(group.id, randomName(), "postgresql", adminPermissions())

            repository.setLinks(
                a.id,
                listOf(
                    ServiceLink(
                        b.id,
                        listOf(ServiceLinkVariable("host", "DB_HOST"), ServiceLinkVariable("port")),
                    ),
                ),
            )

            val variables =
                repository
                    .get(a.id, adminPermissions())!!
                    .links
                    .single()
                    .variables
            variables shouldBe listOf(ServiceLinkVariable("host", "DB_HOST"), ServiceLinkVariable("port"))
            repository.links(a.id).single().variables shouldBe variables

            repository.setLinks(a.id, listOf(ServiceLink(b.id)))
            repository
                .get(a.id, adminPermissions())!!
                .links
                .single()
                .variables shouldHaveSize 0
        }

        @Test
        fun `create persists the wizard configuration as a json value`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val resourceGroup = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val configuration = mapOf("page1" to mapOf("basic" to mapOf("name" to mapOf("value" to "db"))))

            val created =
                repository.create(resourceGroup.id, randomName(), "postgresql", adminPermissions(), configuration)

            val stored =
                repository.configurationRepository.latestValue(
                    ServicesRepository.CONFIGURATION,
                    created.id,
                )
            stored.shouldNotBeNull()
            stored shouldContain "\"value\":\"db\""
        }

        @Test
        fun `update renames a service in place`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val group = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val service = repository.create(group.id, randomName(), "docker", adminPermissions())

            val updated = repository.update(service.id, "renamed", adminPermissions())!!

            updated.id shouldBe service.id
            updated.name.name shouldBe "renamed"
            repository.get(service.id, adminPermissions())?.name?.name shouldBe "renamed"
            repository.list(group.id, adminPermissions()).map { it.id } shouldBe listOf(service.id)
        }

        @Test
        fun `update preserves links and configuration`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val group = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val target = repository.create(group.id, randomName(), "postgresql", adminPermissions())
            val configuration = mapOf("page1" to mapOf("name" to "db"))
            val service = repository.create(group.id, randomName(), "docker", adminPermissions(), configuration)
            repository.setLinks(service.id, listOf(ServiceLink(target.id, listOf(ServiceLinkVariable("host", "DB_HOST")))))

            val updated = repository.update(service.id, service.name.name, adminPermissions())!!

            updated.links.map { it.id } shouldBe listOf(target.id)
            updated.links.single().variables shouldBe listOf(ServiceLinkVariable("host", "DB_HOST"))
            repository.getConfiguration(updated.id, adminPermissions()) shouldBe configuration
        }

        @Test
        fun `name uniqueness rejects a second current service with the same name in a resource group`() {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val group = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val name = randomName()
            repository.create(group.id, name, "docker", adminPermissions())

            shouldThrow<Exception> {
                repository.create(group.id, name, "docker", adminPermissions())
            }
        }
    }
