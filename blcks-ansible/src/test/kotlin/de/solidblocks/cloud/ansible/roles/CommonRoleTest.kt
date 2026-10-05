package de.solidblocks.cloud.ansible.roles

import io.kotest.matchers.maps.shouldContain
import org.junit.jupiter.api.Test

class CommonRoleTest {
    @Test
    fun `the common role installs needrestart by default`() {
        CommonRole().vars shouldContain ("common_needrestart_enabled" to "true")
    }

    @Test
    fun `the common role can leave needrestart out`() {
        CommonRole(needrestart = false).vars shouldContain ("common_needrestart_enabled" to "false")
    }
}
