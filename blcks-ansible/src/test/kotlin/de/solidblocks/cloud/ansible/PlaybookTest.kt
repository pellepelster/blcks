package de.solidblocks.cloud.ansible

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PlaybookTest {
    @Test
    fun `renders a play with a single role`() {
        val rendered =
            playbook {
                play("all") {
                    role("common")
                }
            }.render()

        rendered shouldBe
            """
            ---
            - hosts: all
              roles:
                - role: common
            """.trimIndent() + "\n"
    }

    @Test
    fun `gathers facts unless the play says otherwise`() {
        // The default is stated by its absence: ansible gathers unless told not to, so a play
        // that wants facts renders nothing about them.
        val rendered =
            playbook {
                play("all") {
                    gatherFacts = false
                    role("wireguard")
                }
            }.render()

        rendered shouldBe
            """
            ---
            - hosts: all
              gather_facts: false
              roles:
                - role: wireguard
            """.trimIndent() + "\n"
    }

    @Test
    fun `renders become, play vars and role vars`() {
        val rendered =
            playbook {
                play("vms") {
                    become = true
                    vars {
                        "ansible_python_interpreter" to "/usr/bin/python3"
                    }
                    role("common") {
                        "common_user" to "blcks"
                    }
                }
            }.render()

        rendered shouldBe
            """
            ---
            - hosts: vms
              become: true
              vars:
                ansible_python_interpreter: "/usr/bin/python3"
              roles:
                - role: common
                  common_user: "blcks"
            """.trimIndent() + "\n"
    }

    @Test
    fun `escapes newlines in multi-line var values so they survive yaml parsing`() {
        val rendered =
            playbook {
                play("all") {
                    role("postgres") {
                        "certificate" to "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n"
                    }
                }
            }.render()

        rendered shouldBe
            """
            ---
            - hosts: all
              roles:
                - role: postgres
                  certificate: "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n"
            """.trimIndent() + "\n"
    }

    @Test
    fun `renders multiple plays in declaration order`() {
        val rendered =
            playbook {
                play("web") {
                    role("nginx")
                }
                play("db") {
                    role("postgres")
                }
            }.render()

        rendered shouldBe
            """
            ---
            - hosts: web
              roles:
                - role: nginx
            - hosts: db
              roles:
                - role: postgres
            """.trimIndent() + "\n"
    }
}
