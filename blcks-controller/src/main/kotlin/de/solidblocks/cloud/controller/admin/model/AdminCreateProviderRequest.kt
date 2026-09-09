package de.solidblocks.cloud.controller.admin.model

data class AdminCreateProviderRequest(
    val name: String,
    val type: String,
    /** Optional prose the console shows next to the name; blank is stored as none. */
    val description: String? = null,
)
