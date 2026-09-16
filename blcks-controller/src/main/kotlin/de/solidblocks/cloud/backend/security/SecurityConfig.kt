package de.solidblocks.cloud.backend.security

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.keycloak.KeycloakProperties
import jakarta.servlet.DispatcherType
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
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

/**
 * Stateless OAuth2 resource server. The public endpoints - service info, the whoami probe and the
 * two of sign-up - are open; every other one needs a Keycloak-issued JWT. The admin api takes only
 * the admin API token (see [AdminApiTokenAuthenticationFilter]), the ansible events endpoint only a
 * server's api secret (see [ServerApiTokenAuthenticationFilter]); each of those two filters
 * authenticates its own paths alone, so neither token is an authenticated caller anywhere else. The
 * OpenAPI docs are open so the frontend codegen can fetch the spec.
 */
@Configuration
@EnableWebSecurity
class SecurityConfig(
    private val jwtAuthenticationConverter: SolidblocksJwtAuthenticationConverter,
    private val adminApiTokenAuthenticationFilter: AdminApiTokenAuthenticationFilter,
    private val serverApiTokenAuthenticationFilter: ServerApiTokenAuthenticationFilter,
    private val baseConfiguration: SolidblocksBaseConfiguration,
) {
    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        http
            .csrf { it.disable() }
            .cors {}
            // keycloak-js checks the session by loading the console's
            // silent-check-sso.html in a hidden same-origin iframe; the default
            // DENY blocks that and breaks the login flow
            .headers { headers -> headers.frameOptions { it.sameOrigin() } }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                it
                    // an unauthenticated request producing an error (e.g. a 404) forwards
                    // to /error; without this the error dispatch turns it into a 401
                    .dispatcherTypeMatchers(DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/v1/info", "/api/v1/whoami")
                    .permitAll()
                    // both are rate limited by the controller that serves them
                    .requestMatchers(HttpMethod.POST, "/api/v1/register", "/api/v1/register/resend")
                    .permitAll()
                    // the OpenAPI spec and the swagger ui that renders it (paths from
                    // application.yml); a spec is the contract, not a secret
                    .requestMatchers("/api-docs/**", "/swagger-ui.html", "/swagger-ui/**")
                    .permitAll()
                    // health is unauthenticated for caddy's upstream probes; it is only
                    // served on the management port, which is never proxied nor published
                    .requestMatchers("/actuator/health", "/actuator/health/**")
                    .permitAll()
                    // the console is a public static SPA and authenticates its own API calls
                    // with Keycloak tokens. "/console/" is listed separately, because a path
                    // pattern matches the bare trailing slash as neither of the other two.
                    .requestMatchers("/console", "/console/", "/console/**")
                    .permitAll()
                    // the paths the admin token opens, and the whole of them: the filter
                    // authenticates no other path, this rule admits no other caller
                    .requestMatchers(AdminApiTokenAuthenticationFilter.ADMIN_PATHS)
                    .hasRole("ADMIN")
                    // the paths a machine reaches with the api secret of its server, and the whole
                    // of them: the filter authenticates no other path, this rule admits no other
                    // caller
                    .requestMatchers(
                        HttpMethod.POST,
                        *ServerApiTokenAuthenticationFilter.SERVER_PATHS.toTypedArray(),
                    ).hasRole("SERVER")
                    .anyRequest()
                    .authenticated()
            }.oauth2ResourceServer { resourceServer ->
                resourceServer.jwt { it.jwtAuthenticationConverter(jwtAuthenticationConverter) }
            }.addFilterBefore(adminApiTokenAuthenticationFilter, BearerTokenAuthenticationFilter::class.java)
            .addFilterBefore(serverApiTokenAuthenticationFilter, BearerTokenAuthenticationFilter::class.java)
        return http.build()
    }

    /**
     * The deployed console is a static host calling `api.<root-domain>` cross-origin, so its origin
     * is allowed on the API, in either scheme for ssl-disabled environments. Auth is a bearer token
     * in the header, so there is no credentialed CORS. Local development stays same-origin.
     */
    @Bean
    fun corsConfigurationSource(): CorsConfigurationSource {
        val configuration =
            CorsConfiguration().apply {
                allowedOrigins =
                    listOf(
                        "https://console.${baseConfiguration.rootDomain}",
                        "http://console.${baseConfiguration.rootDomain}",
                    )
                allowedMethods = listOf("GET", "POST", "PUT", "DELETE", "OPTIONS")
                allowedHeaders = listOf("Authorization", "Content-Type")
                // the console is cross origin, and a browser hides every response header
                // it was not told to expose - without this a takeout download arrives
                // with its bytes but no file name
                exposedHeaders = listOf("Content-Disposition")
            }
        return UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/**", configuration)
        }
    }

    /**
     * Validates bearer tokens against the realm JWKs and, beyond signature and expiry, enforces the
     * issuer, the intended client and the token type. Built from the jwk-set-uri rather than the issuer-uri, so the
     * JWKs are fetched on first use and the app boots for the OpenAPI dump without Keycloak.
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
                audienceValidator(setOf(keycloakProperties.clientId, keycloakProperties.cliClientId)),
                tokenTypeValidator(),
            ),
        )
        return decoder
    }

    /**
     * Rejects tokens not issued for one of our clients. Keycloak names the requesting client in
     * `azp` and puts it in `aud` only with an audience mapper, so either is accepted; a token for
     * another client in the same realm fails.
     *
     * There is more than one client, because the CLI uses the device authorization grant, which the
     * console's client does not offer.
     */
    private fun audienceValidator(clientIds: Set<String>): OAuth2TokenValidator<Jwt> =
        OAuth2TokenValidator { jwt ->
            val authorized = jwt.getClaimAsString("azp")
            if (authorized in clientIds || clientIds.any { it in jwt.audience.orEmpty() }) {
                OAuth2TokenValidatorResult.success()
            } else {
                OAuth2TokenValidatorResult.failure(
                    OAuth2Error("invalid_token", "the token is not intended for any of $clientIds", null),
                )
            }
        }

    /**
     * Rejects every token that is not an access token. Keycloak signs ID, refresh and access tokens
     * with the same realm key and names the same `azp` in each, so only its `typ` claim tells them
     * apart (issue #306). A token without `typ` fails as well.
     */
    private fun tokenTypeValidator(): OAuth2TokenValidator<Jwt> =
        OAuth2TokenValidator { jwt ->
            if (jwt.getClaimAsString(TOKEN_TYPE_CLAIM) == ACCESS_TOKEN_TYPE) {
                OAuth2TokenValidatorResult.success()
            } else {
                OAuth2TokenValidatorResult.failure(
                    OAuth2Error("invalid_token", "the token is not an access token", null),
                )
            }
        }

    private companion object {
        /** The Keycloak claim that names the token type, not the `typ` of the JWS header. */
        const val TOKEN_TYPE_CLAIM = "typ"

        /** The [TOKEN_TYPE_CLAIM] value of a Keycloak access token. */
        const val ACCESS_TOKEN_TYPE = "Bearer"
    }
}
