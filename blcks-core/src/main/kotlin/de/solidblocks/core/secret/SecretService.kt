package de.solidblocks.core.secret

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.secrets.SecretEntity
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.secrets.SecretsRepository
import de.solidblocks.core.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.core.env.Environment

class SecretService(
    private val repository: SecretsRepository,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val environment: Environment,
) {
    private val logger = KotlinLogging.logger {}

    fun <ID : EntityId> create(
        type: SecretType<ID>,
        scope: ID,
        plainText: String,
    ): SecretEntity = repository.create(type, scope, encryptWithActiveKey(plainText))

    fun <ID : EntityId> rotate(
        type: SecretType<ID>,
        scope: ID,
        plainText: String,
    ): SecretEntity = repository.rotate(type, scope, encryptWithActiveKey(plainText))

    /** Decrypted active value, or null when the secret does not exist. */
    fun <ID : EntityId> get(
        type: SecretType<ID>,
        scope: ID,
    ): String? = repository.get(type, scope)?.decrypt()

    fun <ID : EntityId> get(
        type: SecretType<ID>,
        scope: ID,
        generation: Int,
    ): String? = repository.get(type, scope, generation)?.decrypt()

    /** Generation metadata (no plaintext), newest first. */
    fun <ID : EntityId> generations(
        type: SecretType<ID>,
        scope: ID,
    ): List<SecretEntity> = repository.listGenerations(type, scope)

    /**
     * The number of the active generation, or null when the secret does not exist. No plaintext,
     * because a caller that only records which generation is current need not decrypt it.
     */
    fun <ID : EntityId> activeGeneration(
        type: SecretType<ID>,
        scope: ID,
    ): Int? = repository.get(type, scope)?.generation

    /**
     * Re-encrypts every secret still on an older key version with the active key, retired
     * generations included, so data encrypted with a historic value stays decryptable. A secret
     * that cannot be re-encrypted is logged and skipped, so one bad row does not block startup.
     */
    @EventListener(ApplicationReadyEvent::class)
    fun rotateSecretKeys() {
        if (environment.isOpenApiProfile()) {
            return
        }

        val activeVersion = baseConfiguration.activeKeyVersion
        val rotated =
            repository.listByKeyVersionBelow(activeVersion).count {
                try {
                    repository.reEncrypt(it.id, it.secret.keyVersion, encryptWithActiveKey(it.decrypt()))
                } catch (e: Exception) {
                    logger.error(e) { "failed to rotate secret ${it.id.uuid} from key version ${it.secret.keyVersion}" }
                    false
                }
            }
        if (rotated > 0) {
            logger.info { "rotated $rotated secrets to key version $activeVersion" }
        }
    }

    private fun encryptWithActiveKey(plainText: String) =
        EncryptedSecret.encrypt(baseConfiguration.activeKey, baseConfiguration.activeKeyVersion, plainText)

    private fun SecretEntity.decrypt() = secret.decrypt(baseConfiguration.keyForVersion(secret.keyVersion))
}
