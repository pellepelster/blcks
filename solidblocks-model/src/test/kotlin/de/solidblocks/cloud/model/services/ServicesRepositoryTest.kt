package de.solidblocks.cloud.model.services

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.status.EntityStatusRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ServicesRepositoryTest
    @Autowired
    constructor(
        private val repository: ServicesRepository,
        private val entityHealthRepository: EntityHealthRepository,
        private val entityStatusRepository: EntityStatusRepository,
    ) {
        @Test
        fun `get surfaces the latest health and status, defaulting to unknown`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service = repository.create(group.id, randomName("service"), "docker", adminPermissions())

            repository.get(service.id, adminPermissions())!!.let {
                it.health.status shouldBe HealthStatus.unknown
                it.status.status shouldBe EntityStatus.unknown
            }

            entityHealthRepository.updateStatus(service.id, HealthStatus.unhealthy)
            entityStatusRepository.updateStatus(service.id, EntityStatus.error)

            repository.get(service.id, adminPermissions())!!.let {
                it.health.status shouldBe HealthStatus.unhealthy
                it.status.status shouldBe EntityStatus.error
            }
        }

        @Test
        fun `create persists a service attached to its resource group`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val resourceGroup =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val name = randomName("service")

            val created = repository.create(resourceGroup.id, name, "docker", adminPermissions())

            created.name shouldBe ServiceName(name)
            created.type shouldBe "docker"
            created.resourceGroup.id shouldBe resourceGroup.id

            repository.get(created.id, adminPermissions())?.name shouldBe ServiceName(name)
            repository.get(ServiceName(name), adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `list by resource group returns only that group's services`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val groupA =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val groupB =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())

            repository.create(groupA.id, randomName("service"), "docker", adminPermissions())
            repository.create(groupA.id, randomName("service"), "docker", adminPermissions())
            repository.create(groupB.id, randomName("service"), "docker", adminPermissions())

            repository.list(groupA.id, adminPermissions()) shouldHaveSize 2
            repository.list(groupB.id, adminPermissions()) shouldHaveSize 1
        }

        @Test
        fun `markDeleted hides the service`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val resourceGroup =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service = repository.create(resourceGroup.id, randomName("service"), "docker", adminPermissions())

            repository.markDeleted(service.id, adminPermissions()) shouldBe true

            repository.get(service.id, adminPermissions()).shouldBeNull()
            repository.get(service.name, adminPermissions(), showDeleted = true).shouldNotBeNull()
        }

        @Test
        fun `markDeleted removes the service's declared links`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val consumer = repository.create(group.id, randomName("service"), "docker", adminPermissions())
            val target = repository.create(group.id, randomName("service"), "postgresql", adminPermissions())
            repository.setLinks(consumer.id, listOf(ServiceLink(target.id, listOf(ServiceLinkVariable("host", "DB_HOST")))))

            repository.markDeleted(consumer.id, adminPermissions()) shouldBe true

            repository.linkedServiceIds(consumer.id) shouldHaveSize 0
            repository.servicesLinkingTo(target.id, adminPermissions()) shouldHaveSize 0
        }

        @Test
        fun `setLinks rejects a self link`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service = repository.create(group.id, randomName("service"), "docker", adminPermissions())

            shouldThrow<IllegalArgumentException> {
                repository.setLinks(service.id, listOf(ServiceLink(service.id)))
            }
        }

        @Test
        fun `setLinks rejects a link to a deleted service and keeps the existing links`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val consumer = repository.create(group.id, randomName("service"), "docker", adminPermissions())
            val live = repository.create(group.id, randomName("service"), "postgresql", adminPermissions())
            val deleted = repository.create(group.id, randomName("service"), "postgresql", adminPermissions())
            repository.markDeleted(deleted.id, adminPermissions()) shouldBe true
            repository.setLinks(consumer.id, listOf(ServiceLink(live.id)))

            shouldThrow<IllegalStateException> {
                repository.setLinks(consumer.id, listOf(ServiceLink(deleted.id)))
            }

            repository.linkedServiceIds(consumer.id) shouldBe listOf(live.id)
        }

        @Test
        fun `markDeleted rejects a service that other services still link to`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val consumer = repository.create(group.id, randomName("service"), "docker", adminPermissions())
            val target = repository.create(group.id, randomName("service"), "postgresql", adminPermissions())
            repository.setLinks(consumer.id, listOf(ServiceLink(target.id)))

            shouldThrow<IllegalStateException> {
                repository.markDeleted(target.id, adminPermissions())
            }

            // the service and the link are untouched
            repository.get(target.id, adminPermissions()).shouldNotBeNull()
            repository.linkedServiceIds(consumer.id) shouldBe listOf(target.id)

            // removing the link unblocks the deletion
            repository.setLinks(consumer.id, emptyList())
            repository.markDeleted(target.id, adminPermissions()) shouldBe true
        }

        @Test
        fun `tenant scoped permissions only expose that tenant's services`(modelTestbed: ModelTestbed) {
            val acme = modelTestbed.tenantsRepository.create("acme", adminPermissions())
            val globex = modelTestbed.tenantsRepository.create("globex", adminPermissions())
            val acmeGroup =
                modelTestbed.resourceGroupsRepository.create(acme.id, randomName("resource-group"), adminPermissions())
            val globexGroup =
                modelTestbed.resourceGroupsRepository.create(globex.id, randomName("resource-group"), adminPermissions())
            repository.create(acmeGroup.id, randomName("service"), "docker", adminPermissions())
            repository.create(globexGroup.id, randomName("service"), "docker", adminPermissions())

            repository.list("srn:acme:*:*".parsePermissions()) shouldHaveSize 1
        }

        @Test
        fun `empty permissions grant no visibility`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val resourceGroup =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service = repository.create(resourceGroup.id, randomName("service"), "docker", adminPermissions())

            repository.list(ResourcePermissions()) shouldHaveSize 0
            repository.get(service.id, ResourcePermissions()).shouldBeNull()
        }

        @Test
        fun `get by name is ambiguous across resource groups and must be scoped`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val groupA =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val groupB =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val shared = ServiceName("shared-service")
            repository.create(groupA.id, shared.name, "docker", adminPermissions())
            repository.create(groupB.id, shared.name, "docker", adminPermissions())

            shouldThrow<IllegalStateException> {
                repository.get(shared, adminPermissions())
            }
        }

        @Test
        fun `setLinks persists and replaces a service's links, exposed as references`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val a = repository.create(group.id, randomName("service"), "docker", adminPermissions())
            val b = repository.create(group.id, randomName("service"), "postgresql", adminPermissions())
            val c = repository.create(group.id, randomName("service"), "docker", adminPermissions())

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
        fun `servicesLinkingTo returns the services that declare a link to the target`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val target = repository.create(group.id, randomName("service"), "postgresql", adminPermissions())
            val consumerA = repository.create(group.id, randomName("service"), "docker", adminPermissions())
            val consumerB = repository.create(group.id, randomName("service"), "docker", adminPermissions())
            val unrelated = repository.create(group.id, randomName("service"), "docker", adminPermissions())

            repository.setLinks(consumerA.id, listOf(ServiceLink(target.id)))
            repository.setLinks(consumerB.id, listOf(ServiceLink(target.id)))

            repository.servicesLinkingTo(target.id, adminPermissions()).map { it.id }.toSet() shouldBe
                setOf(consumerA.id, consumerB.id)
            repository.servicesLinkingTo(unrelated.id, adminPermissions()) shouldHaveSize 0
        }

        @Test
        fun `setLinks persists per-link imported variables with their aliases`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val a = repository.create(group.id, randomName("service"), "docker", adminPermissions())
            val b = repository.create(group.id, randomName("service"), "postgresql", adminPermissions())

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
        fun `create persists the wizard configuration as a json value`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val resourceGroup =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val configuration = mapOf("page1" to mapOf("basic" to mapOf("name" to mapOf("value" to "db"))))

            val created =
                repository.create(resourceGroup.id, randomName("service"), "postgresql", adminPermissions(), configuration)

            val stored =
                repository.configurationRepository.latestValue(
                    ServicesRepository.CONFIGURATION,
                    created.id,
                )
            stored.shouldNotBeNull()
            stored shouldContain "\"value\":\"db\""
        }

        @Test
        fun `update renames a service in place`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val service = repository.create(group.id, randomName("service"), "docker", adminPermissions())

            val updated = repository.update(service.id, "renamed", adminPermissions())!!

            updated.id shouldBe service.id
            updated.name.name shouldBe "renamed"
            repository.get(service.id, adminPermissions())?.name?.name shouldBe "renamed"
            repository.list(group.id, adminPermissions()).map { it.id } shouldBe listOf(service.id)
        }

        @Test
        fun `update preserves links and configuration`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val target = repository.create(group.id, randomName("service"), "postgresql", adminPermissions())
            val configuration = mapOf("page1" to mapOf("name" to "db"))
            val service = repository.create(group.id, randomName("service"), "docker", adminPermissions(), configuration)
            repository.setLinks(service.id, listOf(ServiceLink(target.id, listOf(ServiceLinkVariable("host", "DB_HOST")))))

            val updated = repository.update(service.id, service.name.name, adminPermissions())!!

            updated.links.map { it.id } shouldBe listOf(target.id)
            updated.links.single().variables shouldBe listOf(ServiceLinkVariable("host", "DB_HOST"))
            repository.getConfiguration(updated.id, adminPermissions()) shouldBe configuration
        }

        @Test
        fun `name uniqueness rejects a second current service with the same name in a resource group`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val group =
                modelTestbed.resourceGroupsRepository.create(tenant.id, randomName("resource-group"), adminPermissions())
            val name = randomName("service")
            repository.create(group.id, name, "docker", adminPermissions())

            shouldThrow<Exception> {
                repository.create(group.id, name, "docker", adminPermissions())
            }
        }
    }
