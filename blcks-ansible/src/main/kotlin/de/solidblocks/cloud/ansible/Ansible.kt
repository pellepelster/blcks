package de.solidblocks.cloud.ansible

import de.solidblocks.cloud.ansible.roles.RoleContent
import de.solidblocks.cloud.ansible.roles.RoleMarkers
import de.solidblocks.cloud.ansible.roles.RoleMarkersRole
import de.solidblocks.cloud.ansible.roles.TypedRole
import de.solidblocks.ssh.SshHostKeys
import de.solidblocks.utils.runProcess
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.absolutePathString

class Ansible(
    private val collectionsRoot: Path = BundledAnsibleCollections.root,
) {
    val roleContent = RoleContent(collectionsRoot)

    companion object {
        private val SYSTEM_COLLECTIONS_PATHS =
            listOf("~/.ansible/collections", "/usr/share/ansible/collections")
    }

    data class Host(
        val host: String,
        val user: String,
        val openSshPrivateKey: Path,
        val hostPublicKey: String,
    )

    fun applyRoles(
        vm: Host,
        roles: List<TypedRole>,
        httpNotifyUrl: String? = null,
        httpNotifyToken: String? = null,
        eventMetadata: Map<String, String> = emptyMap(),
        markerScope: String? = null,
        isCancelled: () -> Boolean = { false },
        log: (String) -> Unit = ::println,
    ) {
        val applied =
            roles + listOfNotNull(markerScope?.let { RoleMarkersRole(it, RoleMarkers.of(roles, roleContent)) })

        run(vm, applied, httpNotifyUrl, httpNotifyToken, eventMetadata, isCancelled, log)
    }

    fun removeRoles(
        vm: Host,
        roles: List<TypedRole>,
        httpNotifyUrl: String? = null,
        httpNotifyToken: String? = null,
        eventMetadata: Map<String, String> = emptyMap(),
        markerScope: String? = null,
        isCancelled: () -> Boolean = { false },
        log: (String) -> Unit = ::println,
    ) {
        val removed =
            roles.reversed().mapNotNull { role -> role.removalVars?.let { RemovalRole(role, it) } } +
                listOfNotNull(markerScope?.let { RoleMarkersRole(it, emptyMap(), absent = true) })

        run(vm, removed, httpNotifyUrl, httpNotifyToken, eventMetadata, isCancelled, log)
    }

    private class RemovalRole(
        role: TypedRole,
        override val vars: Map<String, String>,
    ) : TypedRole {
        override val name = role.name
        override val gathersFacts = role.gathersFacts
    }

    private fun run(
        vm: Host,
        applied: List<TypedRole>,
        httpNotifyUrl: String?,
        httpNotifyToken: String?,
        eventMetadata: Map<String, String>,
        isCancelled: () -> Boolean,
        log: (String) -> Unit,
    ) {
        val workdir = Files.createTempDirectory("blcks-ansible-").toFile()

        try {
            val knownHostsFile = File(workdir, "known_hosts")
            knownHostsFile.writeText(SshHostKeys.knownHostsLine(vm.host, vm.hostPublicKey))

            val inventoryFile = File(workdir, "inventory.ini")
            inventoryFile.writeText(
                inventory {
                    group("vms") {
                        host(vm.host) {
                            "ansible_user" to vm.user
                            "ansible_ssh_private_key_file" to vm.openSshPrivateKey.absolutePathString()
                        }
                        vars {
                            "ansible_python_interpreter" to "/usr/bin/python3"
                            "ansible_ssh_common_args" to
                                "-o IdentitiesOnly=yes -o StrictHostKeyChecking=yes -o UserKnownHostsFile=${knownHostsFile.absolutePath}"
                        }
                    }
                }.render(),
            )

            val filesDir = File(workdir, "files").apply { mkdirs() }
            val stagedFiles =
                applied.mapIndexed { index, role ->
                    role.files.mapValues { (key, file) ->
                        File(filesDir, "$index-$key-${file.filename}").also { staged ->
                            file.open().use { content -> staged.outputStream().use(content::copyTo) }
                        }
                    }
                }

            val playbookFile = File(workdir, "playbook.yml")
            playbookFile.writeText(
                playbook {
                    play("all") {
                        gatherFacts = applied.any { it.gathersFacts }

                        applied.forEachIndexed { index, it ->
                            role(it.name) {
                                (it.vars + stagedFiles[index].mapValues { (_, file) -> file.absolutePath })
                                    .forEach { (key, value) -> key to value }
                            }
                        }
                    }
                }.render(),
            )

            runPlaybook(inventoryFile, playbookFile, httpNotifyUrl, httpNotifyToken, eventMetadata, isCancelled, log)
        } finally {
            workdir.deleteRecursively()
        }
    }

    private fun runPlaybook(
        inventory: File,
        playbook: File,
        httpNotifyUrl: String?,
        httpNotifyToken: String?,
        eventMetadata: Map<String, String>,
        isCancelled: () -> Boolean,
        log: (String) -> Unit,
    ) {
        val environment =
            buildMap {
                put(
                    "ANSIBLE_COLLECTIONS_PATH",
                    (listOf(collectionsRoot.absolutePathString()) + SYSTEM_COLLECTIONS_PATHS)
                        .joinToString(":"),
                )
                put("ANSIBLE_HOST_KEY_CHECKING", "true")
                put("ANSIBLE_PIPELINING", "true")
                if (httpNotifyUrl != null) {
                    put("ANSIBLE_CALLBACKS_ENABLED", "blcks.cloud.http_notify")
                    put("ANSIBLE_HTTP_NOTIFY_URL", httpNotifyUrl)
                    put("ANSIBLE_HTTP_NOTIFY_META", Json.encodeToString(eventMetadata))
                    if (httpNotifyToken != null) {
                        put("ANSIBLE_HTTP_NOTIFY_TOKEN", httpNotifyToken)
                    }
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
                isCancelled = isCancelled,
                log = log,
            )
        if (result.exitCode != 0) {
            error("ansible-playbook failed (exit ${result.exitCode})")
        }
    }
}
