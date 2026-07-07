package de.solidblocks.core.lookup

import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.secrets.SecretType

class SecretLookup<ID : EntityId>(
    val type: SecretType<ID>,
    val scope: ID,
) : InfrastructureResourceLookup<SecretRuntime>("${type.secretName}-${scope.uuid}", emptySet())

