package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.providers.ProviderEntity

/**
 * Where a deployment will run, as far as it is known before anything is written: the environment it
 * goes into, and the provider of the server it will use.
 *
 * A pair keeps the server its first deployment chose, so a redeploy reads the provider from that
 * server and a first deployment from the requested server type. Both answers exist before a server
 * does, so a validation using them refuses before one is made.
 *
 * [provider] is null when the deployment gets no server of its own, and when a first deployment
 * names no server type yet, so null means not known.
 */
data class DeploymentPlacement(
    val environment: EnvironmentEntity,
    val provider: ProviderEntity?,
)
