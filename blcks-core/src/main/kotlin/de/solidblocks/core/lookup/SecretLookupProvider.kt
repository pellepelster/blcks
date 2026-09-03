package de.solidblocks.core.lookup

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.core.secret.SecretService
import kotlin.reflect.KClass

class SecretLookupProvider(
    private val secretService: SecretService,
) : ResourceLookupProvider<SecretLookup<*>, SecretRuntime> {
    override suspend fun lookup(
        lookup: SecretLookup<*>,
        context: ProvisionerLookupContext,
    ): SecretRuntime? = resolve(lookup)?.let { SecretRuntime(it) }

    /**
     * The generation the lookup names, or the active one when it names none. A lookup of a
     * retired generation resolves as well as a lookup of the active one: the secret a running
     * deployment provisions with is exactly the one a later rotation retired.
     */
    private fun <ID : EntityId> resolve(lookup: SecretLookup<ID>): String? =
        if (lookup.generation != null) {
            // Not falling back to the active generation: a pinned generation that is gone is a
            // secret this deployment cannot provision with, and resolving the newest one instead
            // would apply a value the machine's clients never received.
            secretService.get(lookup.type, lookup.scope, lookup.generation)
        } else {
            secretService.get(lookup.type, lookup.scope)
        }

    override val supportedLookupType: KClass<*> = SecretLookup::class
}
