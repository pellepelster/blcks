package de.solidblocks.pki

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.util.Base64

class WireguardKeysTest {
    @Test
    fun `generate makes a 32 byte key pair in the base64 spelling wireguard uses`() {
        val pair = WireguardKeys.generate()

        Base64.getDecoder().decode(pair.privateKey).size shouldBe KEY_SIZE
        Base64.getDecoder().decode(pair.publicKey).size shouldBe KEY_SIZE
        pair.privateKey shouldNotBe pair.publicKey
    }

    @Test
    fun `generate makes a different pair every time`() {
        WireguardKeys.generate().privateKey shouldNotBe WireguardKeys.generate().privateKey
    }

    @Test
    fun `the private key is clamped the way wg genkey writes one`() {
        repeat(20) {
            val privateKey = Base64.getDecoder().decode(WireguardKeys.generate().privateKey)

            (privateKey[0].toInt() and 7) shouldBe 0
            (privateKey[31].toInt() and 128) shouldBe 0
            (privateKey[31].toInt() and 64) shouldBe 64
        }
    }

    @Test
    fun `publicKeyOf derives the public half that generate paired with it`() {
        val pair = WireguardKeys.generate()

        WireguardKeys.publicKeyOf(pair.privateKey) shouldBe pair.publicKey
    }

    /**
     * The vector from RFC 7748 section 6.1: Alice's secret and the public key it produces. It pins
     * the derivation to X25519 itself rather than to whatever this code happens to do, so a key
     * that no wireguard would recognise cannot pass.
     */
    @Test
    fun `publicKeyOf agrees with the RFC 7748 test vector`() {
        val alicePrivate = "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"
        val alicePublic = "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a"

        WireguardKeys.publicKeyOf(base64Of(alicePrivate)) shouldBe base64Of(alicePublic)

        val bobPrivate = "5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb"
        val bobPublic = "de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f"

        WireguardKeys.publicKeyOf(base64Of(bobPrivate)) shouldBe base64Of(bobPublic)
    }

    @Test
    fun `requireValidKey accepts what generate makes`() {
        WireguardKeys.requireValidKey(WireguardKeys.generate().publicKey)
    }

    @Test
    fun `requireValidKey rejects what a peer list must never hold`() {
        // not base64
        shouldThrow<IllegalArgumentException> { WireguardKeys.requireValidKey("not a key") }
        // base64, but the wrong length
        shouldThrow<IllegalArgumentException> {
            WireguardKeys.requireValidKey(Base64.getEncoder().encodeToString("short".toByteArray()))
        }
        shouldThrow<IllegalArgumentException> { WireguardKeys.requireValidKey("") }
    }

    private fun base64Of(hex: String) =
        Base64.getEncoder().encodeToString(
            hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
        )

    companion object {
        private const val KEY_SIZE = 32
    }
}
