package de.solidblocks.cloud.controller.admin.model

import de.solidblocks.cloud.model.providers.ProviderEntity

data class AdminProviderResponse(
    val name: String,
    val type: String,
    /** What the console shows next to the name, or null when the provider has none. */
    val description: String?,
)

fun ProviderEntity.toResponse() = AdminProviderResponse(name = name.name, type = type, description = description)
