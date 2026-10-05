package de.solidblocks.ssh

object SshHostKeys {
    const val KEY_TYPE = "ssh-ed25519"

    fun cloudConfigFragment(
        privateKey: String,
        publicKey: String,
    ): String {
        require(privateKey.isNotBlank()) { "the ssh host private key is empty" }
        require(publicKey.trim().startsWith("$KEY_TYPE ")) { "the ssh host public key is not an $KEY_TYPE key" }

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

    fun cloudConfigDocument(
        privateKey: String,
        publicKey: String,
    ) = "#cloud-config\n" + cloudConfigFragment(privateKey, publicKey)

    fun knownHostsLine(
        host: String,
        publicKey: String,
    ): String {
        require(publicKey.trim().startsWith("$KEY_TYPE ")) { "the ssh host public key is not an $KEY_TYPE key" }
        val key =
            publicKey
                .trim()
                .split(" ")
                .take(2)
                .joinToString(" ")
        return "$host $key\n"
    }
}
