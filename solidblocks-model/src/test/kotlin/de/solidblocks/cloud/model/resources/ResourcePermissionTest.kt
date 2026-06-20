package de.solidblocks.cloud.model.resources

import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ResourcePermissionTest {
    @Test
    fun `parses a full wildcard permission`() {
        val permission = ResourcePermission.parse("srn:*:*:*")

        permission.tenant.wildcard shouldBe true
        permission.resourceGroup.wildcard shouldBe true
        permission.environment.wildcard shouldBe true
    }

    @Test
    fun `parses a tenant scoped permission`() {
        val permission = ResourcePermission.parse("srn:acme:*:*")

        permission.tenant.wildcard shouldBe false
        permission.tenant.tenant shouldBe "acme"
        permission.resourceGroup.wildcard shouldBe true
        permission.environment.wildcard shouldBe true
    }

    @Test
    fun `parses a fully concrete permission`() {
        val permission = ResourcePermission.parse("srn:acme:group:prod")

        permission.tenant.tenant shouldBe "acme"
        permission.resourceGroup.resourceGroup shouldBe "group"
        permission.environment.environment shouldBe "prod"
    }

    @Test
    fun `rejects a null permission`() {
        shouldThrow<RuntimeException> { ResourcePermission.parse(null) }
    }

    @Test
    fun `rejects malformed permissions`() {
        shouldThrow<RuntimeException> { ResourcePermission.parse("acme:*:*:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:*:*:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn::*:*") }
    }

    @Test
    fun `rejects a wildcard tenant combined with a concrete child`() {
        // Child names are only unique within a tenant, so these would otherwise match across tenants.
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:group:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:*:prod") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:group:prod") }
    }

    @Test
    fun `allows concrete children under a concrete tenant`() {
        shouldNotThrowAny {
            ResourcePermission.parse("srn:acme:group:*")
            ResourcePermission.parse("srn:acme:*:prod")
            ResourcePermission.parse("srn:acme:group:prod")
        }
    }
}
