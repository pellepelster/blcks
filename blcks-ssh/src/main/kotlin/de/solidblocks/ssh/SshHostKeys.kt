package de.solidblocks.ssh

/**
 * The ssh identity a machine answers with, as the two places it has to be written: into the
 * cloud-config that installs it on the machine's first boot, and into the `known_hosts` file the
 * ssh command line reads it back from.
 *
 * The identity is minted before the machine exists, so that a client knows which key to expect
 * from the very first connection and can refuse anything else. Only ed25519 keys are supported,
 * because that is the one type blcks mints.
 */
object SshHostKeys {
    /** The key type of every host identity blcks mints, as ssh and cloud-init name it. */
    const val KEY_TYPE = "ssh-ed25519"

    /**
     * The cloud-config keys that install [privateKey] as the machine's host key. `ssh_deletekeys`
     * removes the keys the image generated for itself, so the machine is left with this identity
     * only and cannot answer with one nobody knows. Publishing host keys is switched off: the
     * identity is known already, and the console it would be published to is the provider's.
     *
     * The result is a fragment, not a document: a caller that has more to say to cloud-init - a
     * hostname, an account to create - puts the two together itself.
     */
    fun cloudConfigFragment(
        privateKey: String,
        publicKey: String,
    ): String {
        require(privateKey.isNotBlank()) { "the ssh host private key is empty" }
        require(publicKey.trim().startsWith("$KEY_TYPE ")) { "the ssh host public key is not an $KEY_TYPE key" }

        // Built line by line rather than as a raw string: the private key is multi-line, and
        // `trimIndent` would see its lines at no indentation and then strip nothing at all.
        return buildString {
            appendLine("ssh_deletekeys: true")
            appendLine("ssh_publish_hostkeys:")
            appendLine("  enabled: false")
            appendLine("ssh_keys:")
            appendLine("  ed25519_private: |")
            privateKey.trim().lines().forEach { appendLine("    $it") }
            appendLine("  ed25519_public: ${publicKey.trim()}")
        }
    }

    /** [cloudConfigFragment] as a cloud-config document of its own. */
    fun cloudConfigDocument(
        privateKey: String,
        publicKey: String,
    ) = "#cloud-config\n" + cloudConfigFragment(privateKey, publicKey)

    /**
     * The `known_hosts` entry that pins [publicKey] for [host], for everything that reaches a
     * machine through the ssh command line - ansible, and the shell the admin cli opens.
     */
    fun knownHostsLine(
        host: String,
        publicKey: String,
    ): String {
        require(publicKey.trim().startsWith("$KEY_TYPE ")) { "the ssh host public key is not an $KEY_TYPE key" }
        // The comment an openssh public key may carry is a property of the key file, not of the
        // host entry, and openssh reads a third field as a comment - drop it either way.
        val key =
            publicKey
                .trim()
                .split(" ")
                .take(2)
                .joinToString(" ")
        return "$host $key\n"
    }
}
