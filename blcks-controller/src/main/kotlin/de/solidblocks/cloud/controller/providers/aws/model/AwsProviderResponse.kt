package de.solidblocks.cloud.controller.providers.aws.model

data class AwsProviderResponse(
    val name: String,
    val type: String,
    val description: String?,
)
