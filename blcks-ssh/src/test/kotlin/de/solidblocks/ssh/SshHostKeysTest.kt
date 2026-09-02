package de.solidblocks.ssh

import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldMatch
import org.junit.jupiter.api.Test

class SshHostKeysTest {
    private val hostKey = SSHKeyUtils.ED25519.generate().toPem()

    private val privateKey = SSHKeyUtils.ED25519.privateKeyToOpenSsh(hostKey.privateKey)

    private val publicKey = SSHKeyUtils.ED25519.publicKeyToOpenSsh(hostKey.publicKey)

    @Test
    fun `renders the private key as an indented block scalar`() {
        val fragment = SshHostKeys.cloudConfigFragment(privateKey, publicKey)

        assertSoftly {
            fragment shouldContain "ssh_keys:\n  ed25519_private: |\n    -----BEGIN OPENSSH PRIVATE KEY-----"
            fragment shouldContain "    -----END OPENSSH PRIVATE KEY-----\n"
            fragment shouldContain "  ed25519_public: $publicKey\n"

            // every line of the key sits inside the block, or the document is not the yaml it looks like
            fragment
                .lines()
                .dropWhile { it != "  ed25519_private: |" }
                .drop(1)
                .takeWhile { !it.startsWith("  ed25519_public:") }
                .forEach { it shouldMatch Regex("^ {4}\\S.*") }
        }
    }

    @Test
    fun `deletes the keys the image generated and publishes none`() {
        val fragment = SshHostKeys.cloudConfigFragment(privateKey, publicKey)

        assertSoftly {
            fragment shouldContain "ssh_deletekeys: true"
            fragment shouldContain "ssh_publish_hostkeys:\n  enabled: false"
        }
    }

    @Test
    fun `a document is the fragment under a cloud-config header`() {
        val document = SshHostKeys.cloudConfigDocument(privateKey, publicKey)

        document shouldBe "#cloud-config\n" + SshHostKeys.cloudConfigFragment(privateKey, publicKey)
    }

    @Test
    fun `refuses a public key that is not an ed25519 one`() {
        shouldThrow<IllegalArgumentException> {
            SshHostKeys.cloudConfigFragment(privateKey, "ssh-rsa AAAA not-the-type-we-mint")
        }.message shouldContain "not an ssh-ed25519 key"
    }

    @Test
    fun `refuses an empty private key`() {
        shouldThrow<IllegalArgumentException> {
            SshHostKeys.cloudConfigFragment("  ", publicKey)
        }.message shouldContain "empty"
    }

    @Test
    fun `a known hosts entry names the host and drops the key comment`() {
        SshHostKeys.knownHostsLine("192.0.2.10", "$publicKey some-comment") shouldBe "192.0.2.10 $publicKey\n"
    }
}
