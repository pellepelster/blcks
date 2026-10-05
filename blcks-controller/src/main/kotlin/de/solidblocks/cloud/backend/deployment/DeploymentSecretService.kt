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

@Service
class DeploymentSecretService(
    private val repository: DeploymentSecretsRepository,
    private val secretService: SecretService,
) {
    private val logger = KotlinLogging.logger {}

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

    fun generation(
        deployment: DeploymentId,
        type: SecretType<*>,
    ): Int? = repository.generation(deployment, type.secretName)

    fun <ID : EntityId> lookup(
        deployment: DeploymentId,
        type: SecretType<ID>,
        scope: ID,
    ): SecretLookup<ID> = SecretLookup(type, scope, generation(deployment, type))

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
