package de.solidblocks.cloud.backend.security

/**
 * Marker for the authenticated caller a controller receives with `@AuthenticationPrincipal`, in any
 * of the ways a request is authenticated: a user JWT ([SolidblocksJwtPrincipal]), the admin api
 * token ([SolidblocksAdminPrincipal]) or the api secret of a server ([SolidblocksServerPrincipal]).
 *
 * It marks the principal, never the `Authentication` carrying it.
 */
interface SolidblocksPrincipal
