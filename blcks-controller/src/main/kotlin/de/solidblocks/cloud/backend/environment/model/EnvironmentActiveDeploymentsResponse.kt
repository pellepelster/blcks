package de.solidblocks.cloud.backend.environment.model

import de.solidblocks.cloud.backend.deployment.model.DeploymentResponse
import de.solidblocks.cloud.backend.server.model.ServerResponse

data class EnvironmentActiveDeploymentsResponse(
    val servers: List<EnvironmentServerResponse>,
    val withoutServer: List<DeploymentResponse>,
)

data class EnvironmentServerResponse(
    val server: ServerResponse,
    val deployments: List<DeploymentResponse>,
)
