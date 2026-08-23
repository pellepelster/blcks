package de.solidblocks.cloud.model.secrets

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.SecretId
import java.time.Instant

data class SecretEntity(
    override val id: SecretId,
    val type: SecretType<*>,
    val scope: EntityId,
    val generation: Int,
    val secret: EncryptedSecret,
    val retired: Instant?,
    val created: Instant,
    val updated: Instant?,
) : Entity<SecretId> {
    override fun logText() = "secret (${id.uuid})"
}
