package de.solidblocks.cloud.model.utils

import de.solidblocks.cloud.model.SolidblocksBaseConfiguration
import org.springframework.security.crypto.codec.Hex
import org.springframework.security.crypto.encrypt.Encryptors
import java.security.SecureRandom
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

data class EncryptionResult(
    val secret: String,
    val salt: String,
)

@OptIn(ExperimentalEncodingApi::class)
fun encrypt(
    baseConfiguration: SolidblocksBaseConfiguration,
    plainText: String,
): EncryptionResult {
    val secretKey = String(Hex.encode(baseConfiguration.secretKey.toByteArray(Charsets.UTF_8)))
    val salt =
        String(
            Hex.encode(
                ByteArray(16).let {
                    SecureRandom.getInstanceStrong().nextBytes(it)
                    it
                },
            ),
        )

    val encryptor = Encryptors.stronger(secretKey, salt)
    return EncryptionResult(Base64.encode(encryptor.encrypt(plainText.toByteArray())), salt)
}

@OptIn(ExperimentalEncodingApi::class)
fun decrypt(
    baseConfiguration: SolidblocksBaseConfiguration,
    salt: String,
    secret: String,
): String {
    val secretKey = String(Hex.encode(baseConfiguration.secretKey.toByteArray(Charsets.UTF_8)))
    return Encryptors.stronger(secretKey, salt).decrypt(Base64.decode(secret)).toString(Charsets.UTF_8)
}
