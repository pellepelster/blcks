package de.solidblocks.cloud.controller.utils

/**
 * The entity a request names does not exist, or the caller's permissions cannot see it. Answered
 * as a 404, the same as the `?: throw ResponseStatusException(HttpStatus.NOT_FOUND)` a controller
 * writes when it resolves the entity itself.
 *
 * For a service that resolves an entity too deep for its controller to have looked it up first -
 * an id in the request body, or one read on the way through. A service raises this rather than an
 * `IllegalArgumentException`, which is a broken invariant and is answered as the 500 it is.
 *
 * The message names the entity for the log, not for the client: the response carries no body, so
 * an id the caller may not see cannot leak through it.
 */
class EntityNotFoundException(
    message: String,
) : RuntimeException(message)
