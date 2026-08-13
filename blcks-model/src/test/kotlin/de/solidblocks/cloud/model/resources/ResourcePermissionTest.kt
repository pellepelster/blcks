package de.solidblocks.cloud.model.resources

import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ResourcePermissionTest {
    @Test
    fun `parses a full wildcard permission`() {
        val permission = ResourcePermission.parse("srn:*:*:*:*:*")

        permission.service.wildcard shouldBe true
        permission.tenant.wildcard shouldBe true
        permission.resourceGroup.wildcard shouldBe true
        permission.environment.wildcard shouldBe true
        permission.name.wildcard shouldBe true
    }

    @Test
    fun `parses a tenant scoped permission`() {
        val permission = ResourcePermission.parse("srn:*:acme:*:*:*")

        permission.service.wildcard shouldBe true
        permission.tenant.wildcard shouldBe false
        permission.tenant.tenant shouldBe "acme"
        permission.resourceGroup.wildcard shouldBe true
        permission.environment.wildcard shouldBe true
        permission.name.wildcard shouldBe true
    }

    @Test
    fun `parses a fully concrete permission`() {
        val permission = ResourcePermission.parse("srn:cloud:acme:group:prod:db1")

        permission.service.service shouldBe "cloud"
        permission.tenant.tenant shouldBe "acme"
        permission.resourceGroup.resourceGroup shouldBe "group"
        permission.environment.environment shouldBe "prod"
        permission.name.name shouldBe "db1"
    }

    @Test
    fun `rejects a null permission`() {
        shouldThrow<RuntimeException> { ResourcePermission.parse(null) }
    }

    @Test
    fun `rejects malformed permissions`() {
        shouldThrow<RuntimeException> { ResourcePermission.parse("acme:*:*:*:*:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:*:*:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:*:*:*:*:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn::*:*:*:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:*:*:*:") }
    }

    @Test
    fun `rejects the old four segment format`() {
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:*:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:acme:*:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:acme:group:prod") }
    }

    @Test
    fun `rejects a wildcard tenant combined with a concrete child`() {
        // Child names are only unique within a tenant, so these would otherwise match across tenants.
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:*:group:*:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:*:*:prod:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:*:group:prod:*") }
        shouldThrow<RuntimeException> { ResourcePermission.parse("srn:*:*:*:*:db1") }
    }

    @Test
    fun `allows concrete children under a concrete tenant`() {
        shouldNotThrowAny {
            ResourcePermission.parse("srn:*:acme:group:*:*")
            ResourcePermission.parse("srn:*:acme:*:prod:*")
            ResourcePermission.parse("srn:*:acme:group:prod:*")
            ResourcePermission.parse("srn:*:acme:*:*:db1")
            ResourcePermission.parse("srn:*:acme:group:prod:db1")
        }
    }

    @Test
    fun `allows a wildcard service combined with concrete children`() {
        // The service segment is an orthogonal namespace, not a parent of the tenant hierarchy.
        val permission = ResourcePermission.parse("srn:*:acme:group:prod:db1")

        permission.service.wildcard shouldBe true
        permission.name.name shouldBe "db1"
    }

    @Test
    fun `allows a concrete service combined with a wildcard tenant`() {
        val permission = ResourcePermission.parse("srn:cloud:*:*:*:*")

        permission.service.service shouldBe "cloud"
        permission.tenant.wildcard shouldBe true
    }
}
