package de.solidblocks.ssh

/**
 * The ssh identity a machine answers with, in the two places it is written: the cloud-config that
 * installs it on the first boot, and the `known_hosts` file the ssh command line reads.
 *
 * The identity is minted before the machine exists, so a client knows which key to expect from the
 * first connection. Only ed25519 keys are supported, because that is what blcks mints.
 */
object SshHostKeys {
    /** The key type of every host identity blcks mints, as ssh and cloud-init name it. */
    const val KEY_TYPE = "ssh-ed25519"

    /**
     * The cloud-config keys that install [privateKey] as the machine's host key. `ssh_deletekeys`
     * removes the keys the image generated, so the machine answers with this identity alone.
     * Publishing host keys is off, because the identity is known and the console is the provider's.
     *
     * A fragment, not a document: a caller with more to say to cloud-init joins the two itself.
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
