package de.solidblocks.cloud.backend.environment.model

import de.solidblocks.cloud.backend.deployment.model.DeploymentResponse
import de.solidblocks.cloud.backend.server.model.ServerResponse

/**
 * The machines of one environment and what runs on each of them now, which is what the environment
 * view's "Active deployments" tab reads.
 *
 * The machines and the deployments are answered together rather than as two lists the console
 * joins: which machine a deployment sits on is read from its instances, and two requests can
 * disagree while a rollout lands.
 */
data class EnvironmentActiveDeploymentsResponse(
    /** The machines of the environment, oldest first; a destroyed one is left out. */
    val servers: List<EnvironmentServerResponse>,
    /**
     * The active deployments of the environment that no machine in [servers] carries. A pages
     * service is published to a bucket and owns no machine, and a deployment whose machine is gone
     * is here too, so that no rollout of the environment is left out of the answer.
     */
    val withoutServer: List<DeploymentResponse>,
)

/** One machine of the environment and the services that are deployed on it now. */
data class EnvironmentServerResponse(
    val server: ServerResponse,
    /** What runs on this machine now, by service name; empty for a machine nothing was deployed to. */
    val deployments: List<DeploymentResponse>,
)
