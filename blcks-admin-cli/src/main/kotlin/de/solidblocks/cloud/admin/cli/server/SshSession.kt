package de.solidblocks.cloud.admin.cli.server

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.deleteRecursively

/**
 * The files an ssh session to a server needs, in a directory of their own that is removed when
 * the session closes: the private key, the identity the machine has to answer with, and a config
 * that names the host so plain `ssh <name>` reaches it. Nothing of it outlives the call - the key
 * never lands in the user's own ssh directory, and the `known_hosts` file is written per session
 * because a machine of the same name is regularly re-created with an identity of its own.
 */
class SshSession private constructor(
    private val directory: Path,
    val name: String,
) : AutoCloseable {
    val configFile: Path = directory.resolve("config")

    val identityFile: Path = directory.resolve("id")

    val knownHostsFile: Path = directory.resolve("known_hosts")

    /** The ssh invocation reading only this session's config, host name included. */
    fun command(): List<String> = listOf("ssh", "-F", configFile.toString(), name)

    @OptIn(kotlin.io.path.ExperimentalPathApi::class)
    override fun close() {
        directory.deleteRecursively()
    }

    companion object {
        private val OWNER_ONLY = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))

        fun create(
            name: String,
            host: String,
            user: String,
            privateKey: String,
            hostPublicKey: String,
            parent: Path? = null,
        ): SshSession {
            val directory =
                if (parent == null) {
                    Files.createTempDirectory("blcks-ssh-", OWNER_ONLY)
                } else {
                    Files.createTempDirectory(parent, "blcks-ssh-", OWNER_ONLY)
                }
            val session = SshSession(directory, name)

            Files.writeString(session.identityFile, privateKey)
            Files.setPosixFilePermissions(session.identityFile, PosixFilePermissions.fromString("rw-------"))
            // Formatted here rather than taken from blcks-ssh: the cli is a standalone client of
            // the api and carries none of the backend's modules.
            Files.writeString(session.knownHostsFile, knownHostsLine(host, hostPublicKey))
            Files.writeString(
                session.configFile,
                """
                Host $name
                  HostName $host
                  User $user
                  IdentityFile ${session.identityFile}
                  IdentitiesOnly yes
                  StrictHostKeyChecking yes
                  UserKnownHostsFile ${session.knownHostsFile}

                """.trimIndent(),
            )

            return session
        }

        /**
         * [hostPublicKey] pinned for [host]. The comment an openssh public key line may carry
         * belongs to the key file, not to a host entry, so only the type and the key are kept.
         */
        private fun knownHostsLine(
            host: String,
            hostPublicKey: String,
        ) = "$host ${hostPublicKey.trim().split(" ").take(2).joinToString(" ")}" + System.lineSeparator()
    }
}
