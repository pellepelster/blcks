package de.solidblocks.cloud.api.resources

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

/**
 * A resource is identified in its group by its type and its name: that is what a lookup resolves
 * against, and what a resource that scopes something by name - the ansible role markers on a
 * machine, for one - hands to whatever it scopes. Two resources of one type and name are
 * therefore not two resources at all, and a group that holds both is a bug where it is built.
 */
class ResourceGroupNamesTest {
    private class MachineRuntime : BaseInfrastructureResourceRuntime()

    private class MachineLookup(
        name: String,
    ) : BaseResourceLookup<MachineRuntime>(name, emptySet()) {
        override fun logText() = "machine '$name'"
    }

    private class Machine(
        name: String,
    ) : BaseInfrastructureResource<MachineRuntime>(name, emptySet()) {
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
    ) : BaseInfrastructureResource<RolesRuntime>(name, emptySet()) {
        override val lookupType = RolesLookup::class

        override fun asLookup() = RolesLookup(name)

        override fun logText() = "roles '$name'"
    }

    @Test
    fun `a group of resources with names of their own is built`() {
        ResourceGroup("group", listOf(Machine("machine"), Roles("machine-roles")))
    }

    @Test
    fun `a group holding one name twice says which resource it is`() {
        val exception =
            shouldThrow<IllegalArgumentException> {
                ResourceGroup("group", listOf(Machine("machine"), Roles("roles"), Roles("roles")))
            }

        exception.message.shouldContain("resource group 'group'")
        exception.message.shouldContain("roles 'roles'")
    }

    /** One name of two types is two resources: a lookup resolves the type as well as the name. */
    @Test
    fun `a group holding one name for two types is built`() {
        ResourceGroup("group", listOf(Machine("web-1"), Roles("web-1")))
    }
}
