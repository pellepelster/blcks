package de.solidblocks.cloud.controller.services.pages.model

/**
 * The page's name, which is all a page is created with - it is immutable afterwards, so
 * this is the only place it is set. Domains are connected through an update.
 */
data class CreatePageRequest(
    val name: String,
)
