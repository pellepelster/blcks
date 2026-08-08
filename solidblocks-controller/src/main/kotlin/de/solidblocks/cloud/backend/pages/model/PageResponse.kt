package de.solidblocks.cloud.backend.pages.model

data class PageResponse(
    val id: String,
    val name: String,
    val status: String,
    val health: String,
    /** S3 bucket the page's files are uploaded to. */
    val bucket: String,
    /** S3 endpoint to upload them through. */
    val s3Endpoint: String,
    /** Address the page is served under. */
    val url: String,
)
