package de.solidblocks.cloud.backend.environment.model

import de.solidblocks.cloud.model.environments.EnvironmentEntity

data class EnvironmentResponse(
    val id: String,
    val resourceId: String,
    val name: String,
    val publicDefault: Boolean,
)

fun EnvironmentEntity.toResponse() =
    EnvironmentResponse(
        id = id.uuid.toString(),
        resourceId = resourceId.id,
        name = name.name,
        publicDefault = publicDefault,
    )
