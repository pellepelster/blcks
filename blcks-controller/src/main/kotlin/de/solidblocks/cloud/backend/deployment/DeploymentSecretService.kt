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
 * Which generation of a secret a deployment rolled out with, and how everything that reads what a
 * deployment runs asks for it.
 *
 * A deployment already pins the configuration version it rolled out, and a probe, an export, a link
 * and the resource group all read that version rather than the newest one. A secret is the one
 * input the version cannot carry - it is scoped to the service environment, not to the service - so
 * it is pinned separately, here, and read back through the same deployment.
 *
 * Without it a rotated secret reaches the readers of a deployment that is still running the
 * generation before it: the health check logs in with a password the instance has never been told,
 * reports the service unhealthy for holding the password it was rolled out with, and the diff of
 * that deployment reports drift that nothing asked for.
 */
@Service
class DeploymentSecretService(
    private val repository: DeploymentSecretsRepository,
    private val secretService: SecretService,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Records the generation each of [types] is at now as what [deployment] rolled out with.
     *
     * Called when the deployment is created, after its type minted what was missing, and inside
     * that transaction: a pin written for a deployment that is then rolled back would name a
     * rollout that never happened.
     *
     * A type that is at no generation - a secret that neither exists nor was minted - pins nothing
     * for it and is logged. It is not an error here: whether the deployment can run without that
     * secret is the type's own answer, given where the secret is read.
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
     * The generation of [type] that [deployment] rolled out with, or null when it pinned none.
     *
     * Null means "whichever is active" to every caller below. A deployment pins each secret its
     * type declares ([de.solidblocks.cloud.controller.service.ServiceManager.secrets]), so this is
     * for a deployment made before its type declared one - the active generation is then the only
     * answer there is, and it is the answer the readers gave before pinning existed.
     */
    fun generation(
        deployment: DeploymentId,
        type: SecretType<*>,
    ): Int? = repository.generation(deployment, type.secretName)

    /**
     * The lookup a resource of [deployment] names [type] with, pinned to the generation the
     * deployment rolled out with. What a resource group of a deployment uses instead of building a
     * [SecretLookup] itself, so a rotation cannot change what the running deployment provisions.
     */
    fun <ID : EntityId> lookup(
        deployment: DeploymentId,
        type: SecretType<ID>,
        scope: ID,
    ): SecretLookup<ID> = SecretLookup(type, scope, generation(deployment, type))

    /**
     * The value of [type] as [deployment] rolled it out, or null when there is none.
     *
     * For a reader that needs the plaintext outside a resource group - a health probe, an export,
     * the variables handed to a service that links to this one.
     */
    fun <ID : EntityId> secret(
        deployment: DeploymentId,
        type: SecretType<ID>,
        scope: ID,
    ): String? =
        generation(deployment, type)
            ?.let { secretService.get(type, scope, it) }
            ?: secretService.get(type, scope)
}
