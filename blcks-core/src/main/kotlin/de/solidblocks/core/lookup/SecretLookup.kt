package de.solidblocks.core.lookup

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.model.secrets.SecretType

class SecretLookup<ID : EntityId>(
    val type: SecretType<ID>,
    val scope: ID,
    /**
     * Which generation to resolve, or null for the active one.
     *
     * A resource of a deployment names the generation that deployment was made with (see
     * `DeploymentSecretService`), so a rotation does not change what the running deployment
     * provisions: the server keeps the secret its clients hold until the next deployment.
     *
     * Null is for a secret no deployment pins, such as a machine's ssh key or a provider's api key.
     *
     * The generation is part of the lookup's name and so of the resource identity: two generations
     * of one secret are two lookups, or a resource depending on the new one resolves to the old.
     */
    val generation: Int? = null,
) : BaseResourceLookup<SecretRuntime>(
        "${type.secretName}-${scope.uuid}${generation?.let { "-$it" } ?: ""}",
        emptySet(),
    ) {
    override fun logText() = "secret '$name'"
}
