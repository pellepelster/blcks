package de.solidblocks.cloud.backend.security

import de.solidblocks.keycloak.KeycloakProperties
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtIssuerValidator
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter
import org.springframework.security.web.SecurityFilterChain

/**
 * Stateless OAuth2 resource server. The public endpoints (service info, the
 * whoami status probe, and sign-up) are open; every other endpoint requires
 * either a valid Keycloak-issued JWT or the admin API token (see
 * [AdminApiTokenAuthenticationFilter]). The ansible events endpoint is the
 * exception: it accepts only a server's api secret (see
 * [AnsibleApiTokenAuthenticationFilter]). The OpenAPI docs are permitted so the
 * frontend client codegen (generateOpenApiDocs) can fetch the spec.
 */
@Configuration
@EnableWebSecurity
class SecurityConfig(
    private val jwtAuthenticationConverter: SolidblocksJwtAuthenticationConverter,
    private val adminApiTokenAuthenticationFilter: AdminApiTokenAuthenticationFilter,
    private val ansibleApiTokenAuthenticationFilter: AnsibleApiTokenAuthenticationFilter,
) {
    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        http
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                it
                    .requestMatchers(HttpMethod.GET, "/api/v1/info", "/api/v1/whoami")
                    .permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/v1/register")
                    .permitAll()
                    .requestMatchers("/v3/api-docs/**")
                    .permitAll()
                    // the console is a public static SPA; it authenticates its
                    // API calls itself with Keycloak tokens. "/console/" is
                    // listed on its own: path patterns treat the bare trailing
                    // slash as neither "/console" nor a "/console/**" segment.
                    .requestMatchers("/console", "/console/", "/console/**")
                    .permitAll()
                    .requestMatchers("/api/v1/admin/**")
                    .hasRole("ADMIN")
                    .requestMatchers(HttpMethod.POST, AnsibleApiTokenAuthenticationFilter.EVENTS_PATH)
                    .hasRole("ANSIBLE")
                    .anyRequest()
                    .authenticated()
            }.oauth2ResourceServer { resourceServer ->
                resourceServer.jwt { it.jwtAuthenticationConverter(jwtAuthenticationConverter) }
            }.addFilterBefore(adminApiTokenAuthenticationFilter, BearerTokenAuthenticationFilter::class.java)
            .addFilterBefore(ansibleApiTokenAuthenticationFilter, BearerTokenAuthenticationFilter::class.java)
        return http.build()
    }

    /**
     * Validates bearer tokens against the realm JWKs and, beyond the default signature/expiry
     * checks, enforces the issuer and the intended client. Built from the jwk-set-uri (not
     * issuer-uri) so the JWKs are fetched lazily on first use — the app still boots for the
     * OpenAPI dump without Keycloak running.
     */
    @Bean
    fun jwtDecoder(
        @Value("\${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") jwkSetUri: String,
        keycloakProperties: KeycloakProperties,
    ): JwtDecoder {
        val decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build()
        // tokens carry the public (proxied) address as issuer, not the
        // container-network address the backend dials keycloak under
        val issuer = "${keycloakProperties.publicUrl}/realms/${keycloakProperties.realm}"
        decoder.setJwtValidator(
            DelegatingOAuth2TokenValidator(
                JwtValidators.createDefault(),
                JwtIssuerValidator(issuer),
                audienceValidator(keycloakProperties.clientId),
            ),
        )
        return decoder
    }

    /**
     * Rejects tokens not issued for our client. Keycloak names the requesting client in `azp` and
     * only includes it in `aud` when an audience mapper is configured, so accept either — a token
     * minted for a different client in the same realm then fails.
     */
    private fun audienceValidator(clientId: String): OAuth2TokenValidator<Jwt> =
        OAuth2TokenValidator { jwt ->
            if (clientId == jwt.getClaimAsString("azp") || clientId in jwt.audience.orEmpty()) {
                OAuth2TokenValidatorResult.success()
            } else {
                OAuth2TokenValidatorResult.failure(
                    OAuth2Error("invalid_token", "the token is not intended for client '$clientId'", null),
                )
            }
        }
}
