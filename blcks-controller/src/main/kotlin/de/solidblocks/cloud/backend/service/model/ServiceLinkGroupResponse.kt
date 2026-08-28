package de.solidblocks.cloud.backend.service.model

import de.solidblocks.cloud.backend.service.ServiceLinkService

/** One variable group a link to a service can export, with the variable names already rendered. */
data class ServiceLinkGroupResponse(
    val id: String,
    val title: String,
    val description: String?,
    val variables: List<ServiceLinkVariableResponse>,
)

data class ServiceLinkVariableResponse(
    val name: String,
    val description: String,
    val secret: Boolean,
)

fun ServiceLinkService.RenderedGroup.toResponse(): ServiceLinkGroupResponse =
    ServiceLinkGroupResponse(
        id = group.id,
        title = group.title,
        description = group.description,
        variables = variables.map { ServiceLinkVariableResponse(it.name, it.variable.description, it.variable.secret) },
    )
