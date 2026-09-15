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
    /**
     * What the roles this runs hold, for the markers it writes. Read from the same collection the
     * runs are given, so the diff that compares the markers - which reads it from here - cannot
     * digest a different tree than the run that wrote them.
     */
    val roleContent = RoleContent(collectionsRoot)

    companion object {
        /**
         * Ansible's own default collection path, restated because naming
         * `ANSIBLE_COLLECTIONS_PATH` replaces the default rather than adding to it. The roles in
         * the bundled collection reach for `ansible.posix`, `community.general` and
         * `community.postgresql`, which are installed here rather than bundled - see
         * `blcks-ansible/requirements.yml` and the controller Dockerfile.
         */
        private val SYSTEM_COLLECTIONS_PATHS =
            listOf("~/.ansible/collections", "/usr/share/ansible/collections")
    }

    data class Host(
        val host: String,
        val user: String,
        val openSshPrivateKey: Path,
        /**
         * The identity the machine has to answer with, as the openssh public key line. Written into
         * the run's own `known_hosts`, so a run that reaches something else fails.
         */
        val hostPublicKey: String,
    )

    /**
     * [markerScope] is where this run records what it applied, so a later diff reads it back off
     * the machine (see [RoleMarkers]). Null applies the roles and records nothing.
     *
     * [isCancelled] is read while the playbook runs, so a caller drained in seconds does not wait
     * out a run that takes minutes; the process and its children are killed and
     * [de.solidblocks.utils.ProcessCancelledException] raised.
     */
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
        // last, so the markers are only written once every role before them ran through
        val applied =
            roles + listOfNotNull(markerScope?.let { RoleMarkersRole(it, RoleMarkers.of(roles, roleContent)) })

        run(vm, applied, httpNotifyUrl, httpNotifyToken, eventMetadata, isCancelled, log)
    }

    /**
     * Takes [roles] off [vm]: every role with [TypedRole.removalVars] runs with those, in the
     * reverse of the order [applyRoles] installs in. A role without them is left as it is, because
     * it belongs to the machine rather than to whoever applied it.
     *
     * The markers of [markerScope] go last, once every removal went through, so a run that failed
     * half way leaves them and a later diff still reads the roles as applied. Null touches none.
     */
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

    /** [role] told to remove: its removal vars, its need for facts, and none of its files. */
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
            // The machine was given its identity before it booted, so the run knows which key
            // it has to be answered with; it goes with the workdir when the run is over.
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
                            // IdentitiesOnly keeps an ssh agent on the host from offering its own
                            // keys first, which makes the guest stop the login on MaxAuthTries.
                            "ansible_ssh_common_args" to
                                "-o IdentitiesOnly=yes -o StrictHostKeyChecking=yes -o UserKnownHostsFile=${knownHostsFile.absolutePath}"
                        }
                    }
                }.render(),
            )

            // staged beside the playbook and gone with the workdir: throwaway working state for
            // the ansible process, which needs a real path for content the caller holds as bytes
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
                        // A play gathers for whichever of its roles asks, so a run of roles that
                        // all read nothing off the machine skips the round trip entirely.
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
                // The inventory pins the machine's identity in a known_hosts file of its own,
                // so the check is what makes the run reach the machine it meant to reach.
                put("ANSIBLE_HOST_KEY_CHECKING", "true")
                // One ssh round trip per task instead of three: without it every task writes a
                // module to a temp file, runs it, and cleans up. Needs requiretty off in sudoers,
                // which is the default on the debian images every role here asserts it runs on.
                // Connection reuse is already ansible's own default and is left alone.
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
