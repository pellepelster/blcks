package de.solidblocks.keycloak

/**
 * A realm user with the submitted email already exists. The message does not name the email: the
 * exception can reach the log, and the email is PII. On `409 Conflict` Keycloak returns no user id.
 */
class UserAlreadyExistsException : RuntimeException("Keycloak user already exists")
