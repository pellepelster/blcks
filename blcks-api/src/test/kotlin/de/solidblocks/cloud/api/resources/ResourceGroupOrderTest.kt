package de.solidblocks.cloud.api.resources

import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ResourceGroupOrderTest {
    private class MachineRuntime : BaseInfrastructureResourceRuntime()

    private class MachineLookup(
        name: String,
    ) : BaseResourceLookup<MachineRuntime>(name, emptySet()) {
        override fun logText() = "machine '$name'"
    }

    private class Machine(
        name: String,
        dependsOn: Set<BaseResource> = emptySet(),
    ) : BaseInfrastructureResource<MachineRuntime>(name, dependsOn) {
        override val lookupType = MachineLookup::class

        override fun asLookup() = MachineLookup(name)

        override fun logText() = "machine '$name'"
    }

    private class RolesRuntime : BaseInfrastructureResourceRuntime()

    private class RolesLookup(
        name: String,
    ) : BaseResourceLookup<RolesRuntime>(name, emptySet()) {
        override fun logText() = "roles '$name'"
    }

    private class Roles(
        name: String,
        dependsOn: Set<BaseResource> = emptySet(),
    ) : BaseInfrastructureResource<RolesRuntime>(name, dependsOn) {
        override val lookupType = RolesLookup::class

        override fun asLookup() = RolesLookup(name)

        override fun logText() = "roles '$name'"
    }

    private fun order(vararg resources: BaseResource) =
        resources.toList().hierarchicalResourceList().filterIsInstance<BaseInfrastructureResource<*>>()

    @Test
    fun `a resource comes after the resource it depends on`() {
        val machine = Machine("machine")
        val roles = Roles("roles", dependsOn = setOf(machine))

        order(roles, machine) shouldBe listOf(machine, roles)
    }

    @Test
    fun `a resource comes after the resource its lookup stands for`() {
        val machine = Machine("machine")
        val roles = Roles("roles", dependsOn = setOf(machine.asLookup()))

        order(roles, machine) shouldBe listOf(machine, roles)
    }

    @Test
    fun `a resource depending on a resource and on its lookup still comes after it`() {
        val machine = Machine("machine")
        val roles = Roles("roles", dependsOn = setOf(machine, machine.asLookup()))

        order(roles, machine) shouldBe listOf(machine, roles)
    }

    @Test
    fun `a lookup orders behind the resource of its name, not the first of its type`() {
        val first = Machine("first")
        val second = Machine("second")
        val roles = Roles("roles", dependsOn = setOf(second.asLookup()))

        val ordered = order(roles, first, second)

        ordered.indexOf(second) shouldBeLessThan ordered.indexOf(roles)
    }

    @Test
    fun `a lookup to a resource outside the group orders nothing and breaks nothing`() {
        val roles = Roles("roles", dependsOn = setOf(MachineLookup("machine-elsewhere")))

        order(roles) shouldBe listOf(roles)
    }

    @Test
    fun `a chain of dependencies orders from the bottom up`() {
        val machine = Machine("machine")
        val roles = Roles("roles", dependsOn = setOf(machine.asLookup()))
        val onTop = Machine("on-top", dependsOn = setOf(roles.asLookup()))

        order(onTop, roles, machine) shouldBe listOf(machine, roles, onTop)
    }
}
