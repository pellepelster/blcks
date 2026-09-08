package de.solidblocks.cloud.controller.admin.model

/**
 * What the admin cli needs to open a shell on a server. [host], [user], [privateKey] and
 * [hostPublicKey] are null together while the machine has no address or no key installed.
 *
 * [hostPublicKey] is the identity the machine has to answer with, so the cli pins it rather than
 * trusting whatever is at that address.
 */
data class AdminServerSshResponse(
    val name: String,
    val host: String?,
    val user: String?,
    val privateKey: String?,
    val hostPublicKey: String?,
)
