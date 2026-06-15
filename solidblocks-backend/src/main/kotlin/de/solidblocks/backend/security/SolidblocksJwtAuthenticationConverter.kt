package de.solidblocks.backend.security

import org.springframework.core.convert.converter.Converter
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter
import org.springframework.stereotype.Component

/**
 * Turns a validated [Jwt] into an authentication whose principal is a
 * [SolidblocksPrincipal], so controllers can read the caller (and their tenant)
 * via `@AuthenticationPrincipal` without re-parsing claims. Scope/role authorities
 * are carried over via the standard [JwtGrantedAuthoritiesConverter].
 */
@Component
class SolidblocksJwtAuthenticationConverter : Converter<Jwt, AbstractAuthenticationToken> {
    private val authoritiesConverter = JwtGrantedAuthoritiesConverter()

    override fun convert(jwt: Jwt): AbstractAuthenticationToken {
        // Parse the principal and resolve the tenant eagerly so a token that is
        // missing mandatory claims or has ambiguous group membership is denied
        // access (401) at authentication time rather than failing later.
        val principal =
            try {
                SolidblocksPrincipal.fromJwt(jwt).also { it.getTenant() }
            } catch (exception: IllegalArgumentException) {
                throw InvalidBearerTokenException(exception.message ?: "invalid token", exception)
            } catch (exception: IllegalStateException) {
                throw InvalidBearerTokenException(exception.message ?: "invalid token", exception)
            }

        return SolidblocksAuthenticationToken(
            jwt = jwt,
            principal = principal,
            authorities = authoritiesConverter.convert(jwt) ?: emptyList(),
        )
    }
}

class SolidblocksAuthenticationToken(
    private val jwt: Jwt,
    private val principal: SolidblocksPrincipal,
    authorities: Collection<GrantedAuthority>,
) : AbstractAuthenticationToken(authorities) {
    init {
        isAuthenticated = true
    }

    override fun getCredentials(): Any = jwt

    override fun getPrincipal(): Any = principal

    override fun getName(): String = principal.email ?: principal.subject ?: ""
}
