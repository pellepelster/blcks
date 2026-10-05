package de.solidblocks.ssh

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SSHKeyUtilsTest {
    private fun roundTrip(line: String) = SSHKeyUtils.publicKeyToOpenSSH(SSHKeyUtils.publicKeyFromOpenSSH(line))

    @Test
    fun `reads back an ed25519 public key it wrote`() {
        val line = SSHKeyUtils.publicKeyToOpenSSH(SSHKeyUtils.ED25519.generate().public)

        roundTrip(line) shouldBe line
    }

    @Test
    fun `reads back an rsa public key it wrote`() {
        val line = SSHKeyUtils.publicKeyToOpenSSH(SSHKeyUtils.RSA.generate().public)

        roundTrip(line) shouldBe line
    }

    @Test
    fun `reads a public key that carries a comment`() {
        val line = SSHKeyUtils.publicKeyToOpenSSH(SSHKeyUtils.ED25519.generate().public)

        roundTrip("$line root@some-machine") shouldBe line
    }

    @Test
    fun `refuses something that is not a public key`() {
        shouldThrow<Exception> { SSHKeyUtils.publicKeyFromOpenSSH("not-a-key") }
    }
}
