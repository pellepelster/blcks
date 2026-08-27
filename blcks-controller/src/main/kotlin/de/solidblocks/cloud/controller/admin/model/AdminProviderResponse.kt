package de.solidblocks.cloud.controller.admin.model

import de.solidblocks.cloud.model.providers.ProviderEntity

data class AdminProviderResponse(
    val name: String,
    val type: String,
)

fun ProviderEntity.toResponse() = AdminProviderResponse(name = name.name, type = type)
