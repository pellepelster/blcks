package de.solidblocks.cloud.ansible

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class InventoryTest {
    @Test
    fun `renders a group with a host and group vars`() {
        val rendered =
            inventory {
                group("vms") {
                    host("10.0.0.5") {
                        "ansible_user" to "debian"
                        "ansible_ssh_private_key_file" to "/home/user/.ssh/id_ed25519"
                    }
                    vars {
                        "ansible_python_interpreter" to "/usr/bin/python3"
                        "ansible_ssh_common_args" to "-o StrictHostKeyChecking=yes -o UserKnownHostsFile=/run/known_hosts"
                    }
                }
            }.render()

        rendered shouldBe
            """
            [vms]
            10.0.0.5 ansible_user=debian ansible_ssh_private_key_file=/home/user/.ssh/id_ed25519

            [vms:vars]
            ansible_python_interpreter=/usr/bin/python3
            ansible_ssh_common_args=-o StrictHostKeyChecking=yes -o UserKnownHostsFile=/run/known_hosts
            """.trimIndent() + "\n"
    }

    @Test
    fun `preserves host and var declaration order across multiple groups`() {
        val rendered =
            inventory {
                group("web") {
                    host("10.0.0.1")
                    host("10.0.0.2") {
                        "ansible_user" to "root"
                    }
                }
                group("db") {
                    host("10.0.0.9")
                }
            }.render()

        rendered shouldBe
            """
            [web]
            10.0.0.1
            10.0.0.2 ansible_user=root

            [db]
            10.0.0.9
            """.trimIndent() + "\n"
    }

    @Test
    fun `omits the vars section when a group has no vars`() {
        val rendered =
            inventory {
                group("vms") {
                    host("10.0.0.5")
                }
            }.render()

        rendered shouldBe
            """
            [vms]
            10.0.0.5
            """.trimIndent() + "\n"
    }
}
