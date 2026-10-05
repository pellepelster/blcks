package de.solidblocks.cloud.backend.security

import de.solidblocks.cloud.backend.user.PrincipalTenantCache
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.core.convert.converter.Converter
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter
import org.springframework.stereotype.Component

@Component
class SolidblocksJwtAuthenticationConverter(
    private val principalTenants: PrincipalTenantCache,
) : Converter<Jwt, AbstractAuthenticationToken> {
    private val logger = KotlinLogging.logger {}

    private val authoritiesConverter = JwtGrantedAuthoritiesConverter()

    override fun convert(jwt: Jwt): AbstractAuthenticationToken {
        val principal =
            try {
                buildPrincipal(jwt)
            } catch (exception: IllegalArgumentException) {
                throw denied(exception)
            } catch (exception: IllegalStateException) {
                throw denied(exception)
            }

        return SolidblocksAuthenticationToken(
            jwt = jwt,
            principal = principal,
            authorities = authoritiesConverter.convert(jwt) ?: emptyList(),
        )
    }

    private fun denied(cause: Exception): InvalidBearerTokenException {
        logger.info { "token denied: ${cause.message}" }
        return InvalidBearerTokenException(DENIED)
    }

    private fun buildPrincipal(jwt: Jwt): SolidblocksJwtPrincipal {
        val subject = requireNotNull(jwt.subject) { "the token carries no subject" }
        val email = requireNotNull(jwt.getClaimAsString("email")) { "the token carries no email claim" }
        val groups = jwt.getClaimAsStringList("groups") ?: emptyList()

        val tenant = principalTenants.resolve(subject, SolidblocksJwtPrincipal.tenantNameFromGroups(groups))

        return SolidblocksJwtPrincipal(subject, email, groups, tenant.id, tenant.name)
    }

    companion object {
        const val DENIED = "the token is not valid here"
    }
}

class SolidblocksAuthenticationToken(
    private val jwt: Jwt,
    private val principal: SolidblocksJwtPrincipal,
    authorities: Collection<GrantedAuthority>,
) : AbstractAuthenticationToken(authorities) {
    init {
        isAuthenticated = true
    }

    override fun getCredentials(): Any = jwt

    override fun getPrincipal(): Any = principal

    override fun getName(): String = principal.email
}
