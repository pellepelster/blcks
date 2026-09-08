package de.solidblocks.cloud.controller.utils

/**
 * The entity a request names does not exist, or the caller cannot see it. Answered as a 404, like
 * the `?: throw ResponseStatusException(HttpStatus.NOT_FOUND)` a controller writes itself.
 *
 * For a service resolving an entity too deep for its controller to have looked up: an id in the
 * request body, or one read on the way through. A service raises this rather than an
 * `IllegalArgumentException`, which is a broken invariant and answers 500.
 *
 * The message names the entity for the log, not the client: the response carries no body.
 */
class EntityNotFoundException(
    message: String,
) : RuntimeException(message)
