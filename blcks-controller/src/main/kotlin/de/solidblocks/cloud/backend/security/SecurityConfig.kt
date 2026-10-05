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
            .headers { headers -> headers.frameOptions { it.sameOrigin() } }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                it
                    .dispatcherTypeMatchers(DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/v1/info", "/api/v1/whoami")
                    .permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/v1/register", "/api/v1/register/resend")
                    .permitAll()
                    .requestMatchers("/api-docs/**", "/swagger-ui.html", "/swagger-ui/**")
                    .permitAll()
                    .requestMatchers("/actuator/health", "/actuator/health/**")
                    .permitAll()
                    .requestMatchers("/console", "/console/", "/console/**")
                    .permitAll()
                    .requestMatchers(AdminApiTokenAuthenticationFilter.ADMIN_PATHS)
                    .hasRole("ADMIN")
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
                exposedHeaders = listOf("Content-Disposition")
            }
        return UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/**", configuration)
        }
    }

    @Bean
    fun jwtDecoder(
        @Value("\${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") jwkSetUri: String,
        keycloakProperties: KeycloakProperties,
    ): JwtDecoder {
        val decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build()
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
        const val TOKEN_TYPE_CLAIM = "typ"

        const val ACCESS_TOKEN_TYPE = "Bearer"
    }
}
