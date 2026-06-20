package de.solidblocks.cloud.backend.keycloak

/** Thrown when a Keycloak user with the given username already exists. */
class UserAlreadyExistsException(
    username: String,
) : RuntimeException("Keycloak user already exists: $username")
