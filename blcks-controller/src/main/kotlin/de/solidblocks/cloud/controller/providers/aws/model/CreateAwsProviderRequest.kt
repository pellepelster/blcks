package de.solidblocks.cloud.controller.providers.aws.model

data class CreateAwsProviderRequest(
    val name: String,
    val accessKeyId: String,
    val secretAccessKey: String,
    /** Optional prose the console shows next to the name; blank is stored as none. */
    val description: String? = null,
)
