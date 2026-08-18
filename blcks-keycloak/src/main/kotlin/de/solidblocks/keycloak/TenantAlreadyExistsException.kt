package de.solidblocks.keycloak

class TenantAlreadyExistsException(
    name: String,
) : RuntimeException("Keycloak group already exists: $name")
