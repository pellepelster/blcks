package de.solidblocks.storage

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantResourceId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class BlobPathTest {
    private val tenant = TenantResourceId("tenant1")

    @Test
    fun `a tenant only path renders below the tenants directory`() {
        BlobPath(tenant).toString() shouldBe "tenants/tenant1"
    }

    @Test
    fun `a resource id renders as its type directory and id`() {
        BlobPath(tenant, listOf(ServiceResourceId("service1")), listOf("data.bin")).toString() shouldBe
            "tenants/tenant1/services/service1/data.bin"

        BlobPath(tenant, listOf(DeploymentResourceId("deployment1")), listOf("log.txt")).toString() shouldBe
            "tenants/tenant1/deployments/deployment1/log.txt"
    }

    @Test
    fun `resource ids nest in the given order`() {
        BlobPath(
            tenant,
            listOf(ServiceResourceId("service1"), DeploymentResourceId("deployment1")),
            listOf("artifacts", "app.jar"),
        ).toString() shouldBe "tenants/tenant1/services/service1/deployments/deployment1/artifacts/app.jar"
    }

    @Test
    fun `resolve appends segments`() {
        val base = BlobPath(tenant, listOf(ServiceResourceId("service1")))

        base.resolve("data", "index.html").toString() shouldBe "tenants/tenant1/services/service1/data/index.html"
        base.toString() shouldBe "tenants/tenant1/services/service1"
    }

    @Test
    fun `paths with the same components are equal`() {
        BlobPath(tenant, listOf(ServiceResourceId("service1")), listOf("a")) shouldBe
            BlobPath(TenantResourceId("tenant1"), listOf(ServiceResourceId("service1")), listOf("a"))

        BlobPath(tenant, listOf(ServiceResourceId("service1"))) shouldNotBe BlobPath(tenant, listOf(ServiceResourceId("service2")))
    }

    /** Staged writes live at `tenants/.tmp`, so a tenant of that name would collide with them. */
    @Test
    fun `the staging directory is rejected as a tenant`() {
        shouldThrow<IllegalArgumentException> { BlobPath(TenantResourceId(BlobPath.STAGING_DIRECTORY)) }
    }

    @Test
    fun `a tenant may not appear as a nested resource`() {
        shouldThrow<IllegalArgumentException> { BlobPath(tenant, listOf(TenantResourceId("tenant2"))) }
    }

    @Test
    fun `traversal and separator segments are rejected`() {
        listOf("..", ".", "", "a/b").forEach { segment ->
            shouldThrow<IllegalArgumentException> { BlobPath(tenant, emptyList(), listOf(segment)) }
        }
    }

    @Test
    fun `a traversal tenant or resource id is rejected`() {
        shouldThrow<IllegalArgumentException> { BlobPath(TenantResourceId("..")) }
        shouldThrow<IllegalArgumentException> { BlobPath(tenant, listOf(ServiceResourceId("../../escape"))) }
    }

    @Test
    fun `segments may contain spaces and dots`() {
        BlobPath(tenant, emptyList(), listOf("my file.txt", "a.b.c")).toString() shouldBe "tenants/tenant1/my file.txt/a.b.c"
    }
}
