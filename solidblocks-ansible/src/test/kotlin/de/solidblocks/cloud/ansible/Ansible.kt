package de.solidblocks.cloud.ansible

import de.solidblocks.cloud.ansible.extension.LibVirtWrapper
import de.solidblocks.cloud.ansible.kotest.runProcess
import de.solidblocks.cloud.ansible.roles.TypedRole
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.absolutePathString

class Ansible(
    private val collectionsRoot: Path = Path.of("."),
) {
    fun applyRoles(
        vm: LibVirtWrapper.LibVirtVm,
        roles: List<TypedRole>,
        privateKey: String = defaultPrivateKey(),
        httpNotifyUrl: String,
    ) {
        val workdir = Files.createTempDirectory("blcks-ansible-").toFile()
        try {
            val inventoryFile = File(workdir, "inventory.ini")
            inventoryFile.writeText(
                inventory {
                    group("vms") {
                        host(vm.ip) {
                            "ansible_user" to vm.user
                            "ansible_ssh_private_key_file" to privateKey
                        }
                        vars {
                            "ansible_python_interpreter" to "/usr/bin/python3"
                            "ansible_ssh_common_args" to "-o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null"
                        }
                    }
                }.render(),
            )

            val playbookFile = File(workdir, "playbook.yml")
            playbookFile.writeText(
                playbook {
                    play("all") {
                        roles.forEach {
                            role(it.name) {
                                it.vars.forEach { (key, value) -> key to value }
                            }
                        }
                    }
                }.render(),
            )

            runPlaybook(inventoryFile, playbookFile, httpNotifyUrl)
        } finally {
            workdir.deleteRecursively()
        }
    }

    private fun runPlaybook(
        inventory: File,
        playbook: File,
        httpNotifyUrl: String?,
    ) {
        val environment =
            buildMap {
                put("ANSIBLE_COLLECTIONS_PATH", collectionsRoot.absolutePathString())
                put("ANSIBLE_HOST_KEY_CHECKING", "false")
                if (httpNotifyUrl != null) {
                    put("ANSIBLE_CALLBACKS_ENABLED", "blcks.cloud.http_notify")
                    put("ANSIBLE_HTTP_NOTIFY_URL", httpNotifyUrl)
                }
            }

        val result =
            runProcess(
                command =
                    listOf(
                        "ansible-playbook",
                        "-i",
                        inventory.absolutePath,
                        playbook.absolutePath,
                    ),
                directory = collectionsRoot.toFile(),
                environment = environment,
            )
        if (result.exitCode != 0) {
            error("ansible-playbook failed (exit ${result.exitCode})")
        }
    }

    companion object {
        private fun defaultPrivateKey(): String {
            System.getenv("BLCKS_TEST_SSH_PRIVATE_KEY")?.takeIf { it.isNotBlank() }?.let { return expandHome(it) }
            val publicKey = System.getenv("BLCKS_TEST_SSH_KEY")?.takeIf { it.isNotBlank() } ?: "~/.ssh/id_ed25519.pub"
            return expandHome(publicKey.removeSuffix(".pub"))
        }
    }
}
