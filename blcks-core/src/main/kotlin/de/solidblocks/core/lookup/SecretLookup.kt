package de.solidblocks.core.lookup

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.model.secrets.SecretType

class SecretLookup<ID : EntityId>(
    val type: SecretType<ID>,
    val scope: ID,
    val generation: Int? = null,
) : BaseResourceLookup<SecretRuntime>(
        "${type.secretName}-${scope.uuid}${generation?.let { "-$it" } ?: ""}",
        emptySet(),
    ) {
    override fun logText() = "secret '$name'"
}
