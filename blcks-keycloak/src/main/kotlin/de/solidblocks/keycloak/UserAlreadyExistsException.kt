package de.solidblocks.keycloak

class UserAlreadyExistsException(
    username: String,
) : RuntimeException("Keycloak user already exists: $username")
