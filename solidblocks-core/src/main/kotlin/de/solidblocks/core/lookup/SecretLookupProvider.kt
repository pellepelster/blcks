package de.solidblocks.core.lookup

import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import kotlin.reflect.KClass



class SecretLookupProvider(
    private val secretService: SecretService,
) : ResourceLookupProvider<SecretLookup<*>, SecretRuntime> {
    override suspend fun lookup(
        lookup: SecretLookup<*>,
        context: ProvisionerLookupContext,
    ): SecretRuntime? = resolve(lookup)?.let { SecretRuntime(it) }

    private fun <ID : EntityId> resolve(lookup: SecretLookup<ID>): String? = secretService.get(lookup.type, lookup.scope)

    override val supportedLookupType: KClass<*> = SecretLookup::class
}
