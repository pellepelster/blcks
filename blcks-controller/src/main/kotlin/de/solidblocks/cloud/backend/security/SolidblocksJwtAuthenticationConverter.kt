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
        // Parse the principal and resolve its tenant and user eagerly so a token that
        // is missing mandatory claims, has ambiguous group membership, names a tenant
        // that does not exist, or belongs to no user of that tenant is denied access
        // (401) at authentication time rather than failing later.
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

    /**
     * The one answer every denial gives, with the reason written to the log and not carried in it.
     *
     * Spring renders the description of an [InvalidBearerTokenException] into the
     * `error_description` of the 401's `WWW-Authenticate` header, so whatever a reason names goes
     * back over the wire. One answer for every denial also keeps it from saying which check
     * refused - whether the tenant exists here, and whether a user is registered for the token -
     * which a refused caller has no claim to learn.
     *
     * [cause] is logged and then dropped rather than attached, because
     * `OAuth2AuthenticationException(error, cause)` takes `cause.message` as the message of the
     * exception it builds. An attached cause would put the reason back into every log line spring
     * writes for the failure. The reasons name no subject of a user either way (see
     * [buildPrincipal]); this makes that hold whatever a later reason says.
     */
    private fun denied(cause: Exception): InvalidBearerTokenException {
        logger.info { "token denied: ${cause.message}" }
        return InvalidBearerTokenException(DENIED)
    }

    /**
     * No reason below names the subject of the token or the address on it. A subject identifies a
     * person as much as an address does, and every reason reaches the log through [denied]. What a
     * denial is about is read from the tenant it names, whose users the admin api lists.
     *
     * The tenant and the user behind the token are resolved by [PrincipalTenantCache], which
     * refuses the same way and holds what it resolved for a short time. The claims below are the
     * token's own and are read for every request.
     */
    private fun buildPrincipal(jwt: Jwt): SolidblocksJwtPrincipal {
        val subject = requireNotNull(jwt.subject) { "the token carries no subject" }
        val email = requireNotNull(jwt.getClaimAsString("email")) { "the token carries no email claim" }
        val groups = jwt.getClaimAsStringList("groups") ?: emptyList()

        val tenant = principalTenants.resolve(subject, SolidblocksJwtPrincipal.tenantNameFromGroups(groups))

        return SolidblocksJwtPrincipal(subject, email, groups, tenant.id, tenant.name)
    }

    companion object {
        /** What a denied token is told, whichever check denied it. */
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
