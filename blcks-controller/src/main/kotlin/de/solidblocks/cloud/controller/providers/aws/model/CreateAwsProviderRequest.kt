package de.solidblocks.cloud.controller.providers.aws.model

data class CreateAwsProviderRequest(
    val name: String,
    val accessKeyId: String,
    val secretAccessKey: String,
    val description: String? = null,
)
