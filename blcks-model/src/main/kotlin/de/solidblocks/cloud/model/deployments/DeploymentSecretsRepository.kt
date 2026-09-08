package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENT_SECRETS
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * Which generation of each of its service's secrets a deployment was made with.
 *
 * A deployment pins its configuration version, and every reader of what it runs reads that version.
 * A secret is scoped to the service environment, not to the service, so the version cannot carry
 * it and these rows carry the same fact instead.
 *
 * Rows are never updated, like
 * [de.solidblocks.cloud.model.services.ServiceArtifactsRepository]'s: what a deployment ran with
 * does not change. The pinned generation stays readable, because the service-scoped secret types
 * retain their history ([de.solidblocks.cloud.model.secrets.SecretType.retainsHistory]).
 *
 * Secret names rather than types, because the set is whatever the configuration names, which for
 * the postgresql role passwords is not a fixed list.
 */
@Repository
class DeploymentSecretsRepository(
    private val dsl: DSLContext,
) {
    /**
     * Records that [deployment] was made with [generations], keyed by secret name. A deployment of
     * a type that keeps no secrets pins none.
     *
     * Written once, when the deployment is created. A name that is already pinned keeps its
     * generation, because a second write would move a running deployment onto a generation its
     * server never received.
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
