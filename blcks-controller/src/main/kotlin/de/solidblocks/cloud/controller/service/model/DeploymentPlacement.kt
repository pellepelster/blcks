package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.providers.ProviderEntity

/**
 * Where a rollout will run, as far as it is known before the rollout writes anything: the
 * environment it goes into, and the provider of the machine it will use.
 *
 * The machine is decided before it is created. A pair keeps the machine its first deployment chose,
 * so a redeploy reads the provider from that machine; a first deployment reads it from the server
 * type the request names. Both answers are there before a machine exists, so a validation that uses
 * them refuses before one is made.
 *
 * [provider] is null when the deployment gets no machine of its own - a service type that runs on
 * shared infrastructure - and when a first deployment names no server type yet. A null is thus "not
 * known", never "a different one".
 */
data class DeploymentPlacement(
    val environment: EnvironmentEntity,
    val provider: ProviderEntity?,
)
