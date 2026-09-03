package de.solidblocks.core.lookup

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.model.secrets.SecretType

class SecretLookup<ID : EntityId>(
    val type: SecretType<ID>,
    val scope: ID,
    /**
     * Which generation to resolve, or null for whichever one is active.
     *
     * A resource of a deployment names the generation that deployment rolled out with (see
     * `DeploymentSecretService`), so a rotation does not silently change what the running
     * deployment provisions: the machine keeps the secret its clients hold until the deployment of
     * the next configuration version brings the new one.
     *
     * Null is for a secret no deployment pins - a machine's ssh key, a provider's api key - which
     * has one live value and nothing to pin it against.
     *
     * The generation is part of the lookup's name, and so of the resource identity: two generations
     * of one secret have to be two lookups, or a resource that depends on the new one resolves to
     * the one already applied.
     */
    val generation: Int? = null,
) : BaseResourceLookup<SecretRuntime>(
        "${type.secretName}-${scope.uuid}${generation?.let { "-$it" } ?: ""}",
        emptySet(),
    ) {
    override fun logText() = "secret '$name'"
}
