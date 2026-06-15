package de.solidblocks.backend.service.model

data class CreateServiceFromWizardRequest(
    val type: String,
    val name: String,
    val configuration: Map<String, Any>,
)
