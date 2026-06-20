package de.solidblocks.cloud.backend.keycloak

/** Thrown when a Keycloak group (tenant) with the given name already exists. */
class TenantAlreadyExistsException(
    name: String,
) : RuntimeException("Keycloak group already exists: $name")
