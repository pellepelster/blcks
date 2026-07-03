package de.solidblocks.base

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test

class EncryptedSecretTest {
    @Test
    fun `encrypt and decrypt round-trip with the matching key`() {
        val secret = EncryptedSecret.encrypt("the-key", 3, "the-plaintext")

        secret.keyVersion shouldBe 3
        secret.ciphertext shouldNotBe "the-plaintext"
        secret.decrypt("the-key") shouldBe "the-plaintext"
    }

    @Test
    fun `decrypt with the wrong key fails`() {
        val secret = EncryptedSecret.encrypt("the-key", 1, "the-plaintext")

        shouldThrow<IllegalStateException> {
            secret.decrypt("the-wrong-key")
        }
    }

    @Test
    fun `toString does not expose the secret material`() {
        val secret = EncryptedSecret.encrypt("the-key", 1, "the-plaintext")

        secret.toString() shouldNotContain "the-plaintext"
        secret.toString() shouldNotContain secret.ciphertext
        secret.toString() shouldNotContain secret.salt
    }

    @Test
    fun `encrypting the same plaintext twice produces different ciphertexts`() {
        val first = EncryptedSecret.encrypt("the-key", 1, "the-plaintext")
        val second = EncryptedSecret.encrypt("the-key", 1, "the-plaintext")

        first.ciphertext shouldNotBe second.ciphertext
        first.salt shouldNotBe second.salt
    }
}
