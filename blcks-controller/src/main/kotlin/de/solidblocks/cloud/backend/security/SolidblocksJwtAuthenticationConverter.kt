package de.solidblocks.cloud.backend.security

import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import org.springframework.core.convert.converter.Converter
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter
import org.springframework.stereotype.Component

@Component
class SolidblocksJwtAuthenticationConverter(
    private val tenantsService: TenantsService,
    private val userService: UserService,
) : Converter<Jwt, AbstractAuthenticationToken> {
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

    private fun buildPrincipal(jwt: Jwt): SolidblocksJwtPrincipal {
        val subject = requireNotNull(jwt.subject) { "token is missing a subject" }
        val email = requireNotNull(jwt.getClaimAsString("email")) { "token is missing the email claim" }
        val groups = jwt.getClaimAsStringList("groups") ?: emptyList()

        val tenantName = SolidblocksJwtPrincipal.tenantNameFromGroups(groups)
        val tenant =
            tenantsService.getByName(tenantName, adminPermissions())
                ?: throw IllegalStateException("no tenant found for '${tenantName.name}'")

        // The tenant the token claims is only half the answer: the group naming it lives in
        // Keycloak, and every request read under these permissions reads that tenant's data.
        // Registration writes the user on both sides at once, so the row is what says the
        // caller really is a member - a token whose group was changed (or minted for a user
        // this side never saw) is denied here rather than served another tenant's data.
        val user =
            userService.getBySub(subject)
                ?: throw IllegalStateException("no user found for subject '$subject'")

        check(user.tenant == tenant.id) {
            "user '$subject' belongs to a different tenant than the token's '${tenantName.name}'"
        }

        return SolidblocksJwtPrincipal(subject, email, groups, tenant.id, tenant.name)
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
