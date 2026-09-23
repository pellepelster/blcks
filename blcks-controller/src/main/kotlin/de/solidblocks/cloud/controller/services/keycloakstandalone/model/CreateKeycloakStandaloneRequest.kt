package de.solidblocks.cloud.controller.services.keycloakstandalone.model

/** The service's name, which is all a keycloak-standalone service is created with; it is immutable afterwards. */
data class CreateKeycloakStandaloneRequest(
    val name: String,
)
