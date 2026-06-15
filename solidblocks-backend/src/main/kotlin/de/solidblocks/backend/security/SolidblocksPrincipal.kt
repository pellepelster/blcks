package de.solidblocks.backend.security

import org.springframework.security.oauth2.jwt.Jwt

/**
 * The authenticated caller, derived from the validated JWT. [subject] and [email]
 * are mandatory and the caller must belong to at least one [groups] entry; a token
 * lacking any of these is rejected at parse time (see [fromJwt]).
 *
 * Group membership is carried as full paths (e.g. "/acme", "/acme/env1"); the first
 * path segment is the caller's tenant. All groups must share the same first segment,
 * otherwise the membership is ambiguous and access is denied (see [getTenant]).
 */
data class SolidblocksPrincipal(
    val subject: String,
    val email: String,
    val groups: List<String>,
) {
    init {
        require(subject.isNotBlank()) { "principal subject must not be blank" }
        require(email.isNotBlank()) { "principal email must not be blank" }
        require(groups.isNotEmpty()) { "principal must belong to at least one group" }
    }

    /**
     * The tenant the caller belongs to: the common first-level segment of every
     * group path ("/acme" and "/acme/env1" both yield "acme"). Throws when the
     * groups do not all share the same first segment, so an ambiguous token is
     * denied access.
     */
    fun getTenant(): String {
        val firstLevels =
            groups
                .map { path -> path.split("/").filter(String::isNotEmpty).firstOrNull() }
                .toSet()

        check(firstLevels.size == 1 && firstLevels.first() != null) {
            "ambiguous group membership: all groups must share the same tenant, but found $groups"
        }

        return firstLevels.first()!!
    }

    companion object {
        fun fromJwt(jwt: Jwt): SolidblocksPrincipal {
            val subject = jwt.subject
            val email = jwt.getClaimAsString("email")
            val groups = jwt.getClaimAsStringList("groups") ?: emptyList()

            requireNotNull(subject) { "token is missing a subject" }
            requireNotNull(email) { "token is missing the email claim" }

            return SolidblocksPrincipal(subject, email, groups)
        }
    }
}
