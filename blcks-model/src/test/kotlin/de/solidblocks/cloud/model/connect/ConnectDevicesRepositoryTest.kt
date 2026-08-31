package de.solidblocks.cloud.model.connect

import de.solidblocks.base.entities.ConnectDeviceName
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ConnectDevicesRepositoryTest
    @Autowired
    constructor(
        private val repository: ConnectDevicesRepository,
    ) {
        @Test
        fun `ensure enrolls a device the tenant has not seen`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val device = repository.ensure(tenant.id, "laptop", KEY_ONE, adminPermissions())

            device.name shouldBe ConnectDeviceName("laptop")
            device.publicKey shouldBe KEY_ONE
            device.address shouldBe "10.190.0.2"
            device.tenant.id shouldBe tenant.id
            device.lastSeen.shouldBeNull()
        }

        @Test
        fun `ensure returns the same device for a key it already holds`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val first = repository.ensure(tenant.id, "laptop", KEY_ONE, adminPermissions())
            // a second connect from the same machine, even proposing another name
            val second = repository.ensure(tenant.id, "renamed", KEY_ONE, adminPermissions())

            second.id shouldBe first.id
            second.name shouldBe first.name
            repository.list(tenant.id, adminPermissions()) shouldHaveSize 1
        }

        @Test
        fun `ensure gives each device its own address`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val first = repository.ensure(tenant.id, "one", KEY_ONE, adminPermissions())
            val second = repository.ensure(tenant.id, "two", KEY_TWO, adminPermissions())

            first.address shouldBe "10.190.0.2"
            second.address shouldBe "10.190.0.3"
        }

        @Test
        fun `ensure numbers a name another device already has, rather than failing`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            // two people, two laptops, one hostname - which must not stop either from connecting
            repository.ensure(tenant.id, "laptop", KEY_ONE, adminPermissions())
            val second = repository.ensure(tenant.id, "laptop", KEY_TWO, adminPermissions())

            second.name shouldBe ConnectDeviceName("laptop-2")
        }

        @Test
        fun `ensure reuses the address of a device that was removed`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val first = repository.ensure(tenant.id, "one", KEY_ONE, adminPermissions())
            repository.ensure(tenant.id, "two", KEY_TWO, adminPermissions())
            repository.delete(first.id, adminPermissions())

            val third = repository.ensure(tenant.id, "three", KEY_THREE, adminPermissions())

            third.address shouldBe first.address
        }

        @Test
        fun `two tenants do not see each other's devices, and may hold the same key`(modelTestbed: ModelTestbed) {
            val first = modelTestbed.tenantFixture().tenant
            val second = modelTestbed.tenantFixture().tenant

            repository.ensure(first.id, "laptop", KEY_ONE, adminPermissions())
            repository.ensure(second.id, "laptop", KEY_ONE, adminPermissions())

            repository.list(first.id, adminPermissions()) shouldHaveSize 1
            repository.list(second.id, adminPermissions()) shouldHaveSize 1
            // each allocates from its own range, so both start at the beginning
            repository.list(first.id, adminPermissions()).single().address shouldBe "10.190.0.2"
            repository.list(second.id, adminPermissions()).single().address shouldBe "10.190.0.2"
        }

        @Test
        fun `getByPublicKey finds the device holding a key`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val device = repository.ensure(tenant.id, "laptop", KEY_ONE, adminPermissions())

            repository.getByPublicKey(tenant.id, KEY_ONE, adminPermissions())?.id shouldBe device.id
            repository.getByPublicKey(tenant.id, KEY_TWO, adminPermissions()).shouldBeNull()
        }

        @Test
        fun `touch records that the device was used`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val device = repository.ensure(tenant.id, "laptop", KEY_ONE, adminPermissions())

            repository.touch(device.id)

            repository.get(device.id, adminPermissions())!!.lastSeen.shouldNotBeNull()
        }

        @Test
        fun `devices are listed in a stable order, so the peer list does not rewrite itself`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            repository.ensure(tenant.id, "one", KEY_ONE, adminPermissions())
            repository.ensure(tenant.id, "two", KEY_TWO, adminPermissions())
            repository.ensure(tenant.id, "three", KEY_THREE, adminPermissions())

            val first = repository.list(tenant.id, adminPermissions()).map { it.id.uuid }
            val second = repository.list(tenant.id, adminPermissions()).map { it.id.uuid }

            first shouldBe second
            first shouldHaveSize 3
        }

        @Test
        fun `delete removes the device`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val device = repository.ensure(tenant.id, "laptop", KEY_ONE, adminPermissions())

            repository.delete(device.id, adminPermissions()) shouldBe true

            repository.get(device.id, adminPermissions()).shouldBeNull()
            repository.delete(device.id, adminPermissions()) shouldBe false
        }

        @Test
        fun `a device gets a resource id of its own`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val first = repository.ensure(tenant.id, "one", KEY_ONE, adminPermissions())
            val second = repository.ensure(tenant.id, "two", KEY_TWO, adminPermissions())

            first.resourceId.id shouldNotBe second.resourceId.id
        }

        companion object {
            // Real base64 curve25519 keys; nothing here checks them, but a device's key is what
            // the peer list carries and a test holding rubbish would read as if it did not matter.
            private const val KEY_ONE = "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg="

            private const val KEY_TWO = "TrMvSoP4jYQlY6RIzBgbssQqY3vxI2Pi+y71lOWWXX0="

            private const val KEY_THREE = "K5sf9OXWMr0mNyBOTFqNBFTytUYqBLp9wTVKrIuBFTM="
        }
    }
