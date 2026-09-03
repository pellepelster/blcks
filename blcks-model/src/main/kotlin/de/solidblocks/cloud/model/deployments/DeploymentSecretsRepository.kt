package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENT_SECRETS
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * Which generation of each of its service's secrets a deployment rolled out with.
 *
 * A deployment pins the configuration version it rolled out, and every reader of what a deployment
 * runs reads that version rather than the newest one. A secret cannot be carried by that version -
 * it is scoped to the service environment, not to the service - so these rows carry the same fact
 * for secrets, and a reader resolves the generation here instead of taking whichever one is active.
 *
 * Rows are never updated, like [de.solidblocks.cloud.model.services.ServiceArtifactsRepository]'s:
 * a deployment is one rollout, and what it rolled out does not change. The generation a row names
 * stays readable because the service-scoped secret types retain their history
 * ([de.solidblocks.cloud.model.secrets.SecretType.retainsHistory]).
 *
 * Secret *names* rather than types: the set of them is whatever the deployment's configuration
 * names, which for the postgresql role passwords is not a fixed list.
 */
@Repository
class DeploymentSecretsRepository(
    private val dsl: DSLContext,
) {
    /**
     * Records that [deployment] rolled out with [generations], keyed by secret name. A deployment
     * of a type that keeps no secrets pins none.
     *
     * Written once, when the deployment is created. A name that is already pinned keeps the
     * generation it has: the pin is what the rollout carries, and a second write would move a
     * running deployment onto a generation its machine never received.
     */
    @Transactional
    fun pin(
        deployment: DeploymentId,
        generations: Map<String, Int>,
    ) {
        if (generations.isEmpty()) return

        val now = modelNow()
        dsl
            .batch(
                generations.map { (name, generation) ->
                    dsl
                        .insertInto(DEPLOYMENT_SECRETS)
                        .columns(
                            DEPLOYMENT_SECRETS.DEPLOYMENT,
                            DEPLOYMENT_SECRETS.NAME,
                            DEPLOYMENT_SECRETS.GENERATION,
                            DEPLOYMENT_SECRETS.CREATED,
                        ).values(deployment.uuid, name, generation, now)
                        .onConflictDoNothing()
                },
            ).execute()
    }

    /** The generation of [name] this deployment rolled out with, or null when it pinned none. */
    fun generation(
        deployment: DeploymentId,
        name: String,
    ): Int? =
        dsl
            .select(DEPLOYMENT_SECRETS.GENERATION)
            .from(DEPLOYMENT_SECRETS)
            .where(DEPLOYMENT_SECRETS.DEPLOYMENT.eq(deployment.uuid).and(DEPLOYMENT_SECRETS.NAME.eq(name)))
            .fetchOne()
            ?.value1()

    /** Every generation this deployment pinned, by secret name; empty when it pinned none. */
    fun generations(deployment: DeploymentId): Map<String, Int> =
        dsl
            .select(DEPLOYMENT_SECRETS.NAME, DEPLOYMENT_SECRETS.GENERATION)
            .from(DEPLOYMENT_SECRETS)
            .where(DEPLOYMENT_SECRETS.DEPLOYMENT.eq(deployment.uuid))
            .fetch()
            .mapNotNull { record ->
                val name = record.value1() ?: return@mapNotNull null
                val generation = record.value2() ?: return@mapNotNull null
                name to generation
            }.toMap()
}
