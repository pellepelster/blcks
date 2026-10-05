package de.solidblocks.cloud.admin.cli.server

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.deleteRecursively

class SshSession private constructor(
    private val directory: Path,
    val name: String,
) : AutoCloseable {
    val configFile: Path = directory.resolve("config")

    val identityFile: Path = directory.resolve("id")

    val knownHostsFile: Path = directory.resolve("known_hosts")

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

        private fun knownHostsLine(
            host: String,
            hostPublicKey: String,
        ) = "$host ${hostPublicKey.trim().split(" ").take(2).joinToString(" ")}" + System.lineSeparator()
    }
}
