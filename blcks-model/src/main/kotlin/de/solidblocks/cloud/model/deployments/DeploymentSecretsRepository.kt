package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENT_SECRETS
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class DeploymentSecretsRepository(
    private val dsl: DSLContext,
) {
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
