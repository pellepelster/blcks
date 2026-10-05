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

    fun <ID : EntityId> get(
        type: SecretType<ID>,
        scope: ID,
    ): String? = repository.get(type, scope)?.decrypt()

    fun <ID : EntityId> get(
        type: SecretType<ID>,
        scope: ID,
        generation: Int,
    ): String? = repository.get(type, scope, generation)?.decrypt()

    fun <ID : EntityId> generations(
        type: SecretType<ID>,
        scope: ID,
    ): List<SecretEntity> = repository.listGenerations(type, scope)

    fun <ID : EntityId> activeGeneration(
        type: SecretType<ID>,
        scope: ID,
    ): Int? = repository.get(type, scope)?.generation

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
