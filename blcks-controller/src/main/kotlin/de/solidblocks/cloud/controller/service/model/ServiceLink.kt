package de.solidblocks.cloud.controller.service.model

import de.solidblocks.base.entities.ServiceId

data class ServiceLinkVariableGroup(
    val id: String,
    val title: String,
    val description: String?,
    val segment: String?,
    val variables: List<ServiceLinkVariable>,
)

data class ServiceLinkVariable(
    val name: String,
    val description: String,
    val secret: Boolean = false,
)

data class ServiceLinkConfiguration(
    val target: ServiceId,
    val groups: Set<String>,
)
