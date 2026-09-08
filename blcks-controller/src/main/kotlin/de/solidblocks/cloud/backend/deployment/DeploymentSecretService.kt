package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.deployments.DeploymentSecretsRepository
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.secret.SecretService
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * Which generation of a secret a deployment was made with, and how every reader of a running
 * deployment asks for it.
 *
 * A deployment pins its configuration version, and a probe, an export, a link and the resource
 * group read that version rather than the newest. A secret is scoped to the service environment,
 * not to the service, so the version cannot carry it and it is pinned here instead.
 *
 * Without the pin, a rotated secret would reach the readers of a deployment still running the
 * generation before it: the health check would log in with a password the instance was never told,
 * and the diff would report drift that nothing asked for.
 */
@Service
class DeploymentSecretService(
    private val repository: DeploymentSecretsRepository,
    private val secretService: SecretService,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Records the generation each of [types] is at now as what [deployment] was made with.
     *
     * Called when the deployment is created, after its type minted what was missing, and inside
     * that transaction, so a rolled-back create leaves no pin behind.
     *
     * A type at no generation pins nothing and is logged. Whether the deployment can run without
     * that secret is the type's own answer, where the secret is read.
     */
    @Transactional
    fun <ID : EntityId> pin(
        deployment: DeploymentId,
        scope: ID,
        types: List<SecretType<ID>>,
    ) {
        val generations =
            types.mapNotNull { type ->
                val generation = secretService.activeGeneration(type, scope)
                if (generation == null) {
                    logger.warn { "secret '${type.secretName}' of ${scope.uuid} does not exist, deployment pins no generation for it" }
                    null
                } else {
                    type.secretName to generation
                }
            }

        repository.pin(deployment, generations.toMap())
    }

    /**
     * The generation of [type] that [deployment] was made with, or null when it pinned none, which
     * every caller below reads as the active one. A deployment pins each secret its type declares
     * ([de.solidblocks.cloud.controller.service.ServiceManager.secrets]), so null is for a
     * deployment made before the type declared it.
     */
    fun generation(
        deployment: DeploymentId,
        type: SecretType<*>,
    ): Int? = repository.generation(deployment, type.secretName)

    /**
     * The lookup a resource of [deployment] names [type] with, pinned to the generation the
     * deployment was made with. A resource group uses this instead of building a [SecretLookup]
     * itself, so a rotation cannot change what the running deployment provisions.
     */
    fun <ID : EntityId> lookup(
        deployment: DeploymentId,
        type: SecretType<ID>,
        scope: ID,
    ): SecretLookup<ID> = SecretLookup(type, scope, generation(deployment, type))

    /**
     * The value of [type] as [deployment] was made with, or null when there is none. For a reader
     * that needs the plaintext outside a resource group: a health probe, an export, the variables
     * handed to a linked service.
     *
     * A pinned generation that resolves to nothing answers null, not the active generation, the
     * same way [de.solidblocks.core.lookup.SecretLookupProvider] resolves the pin for a resource
     * group. The active generation is what a rotation minted after this deployment, and handing it
     * out is the condition the pin prevents. The reader gets no secret, and the warning names the
     * deployment and the generation.
     *
     * Every pinned type retains its history
     * ([de.solidblocks.cloud.model.secrets.SecretType.retainsHistory]), so a pinned generation
     * usually stays readable. That is a rule of the types, not of this method.
     *
     * Only a deployment that pinned no generation reads the active one - see [generation].
     */
    fun <ID : EntityId> secret(
        deployment: DeploymentId,
        type: SecretType<ID>,
        scope: ID,
    ): String? {
        val generation = generation(deployment, type) ?: return secretService.get(type, scope)

        return secretService.get(type, scope, generation).also {
            if (it == null) {
                logger.warn {
                    "deployment ${deployment.uuid} pins generation $generation of secret " +
                        "'${type.secretName}', which no longer exists"
                }
            }
        }
    }
}
