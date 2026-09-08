package de.solidblocks.cloud.ansible.roles

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class RoleMarkersRoleTest {
    @Test
    fun `passes the scope and the markers as json`() {
        val role = RoleMarkersRole("deployment1", mapOf("blcks.cloud.common" to "aaaa"))

        role.name shouldBe "blcks.cloud.role_markers"
        role.vars shouldContain ("role_markers_scope" to "deployment1")
        // a role var is a string, so the map travels as json and the role parses it
        role.vars shouldContain ("role_markers" to """{"blcks.cloud.common":"aaaa"}""")
    }

    @Test
    fun `a run applying nothing still says so, so stale markers are removed`() {
        RoleMarkersRole("deployment1", emptyMap()).vars shouldContain ("role_markers" to "{}")
    }

    @Test
    fun `a scope that is not a path segment is refused where it is stated`() {
        shouldThrow<IllegalArgumentException> { RoleMarkersRole("../../etc", emptyMap()) }
    }
}
