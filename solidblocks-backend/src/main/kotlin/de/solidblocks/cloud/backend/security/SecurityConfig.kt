package de.solidblocks.cloud.backend.security

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter
import org.springframework.security.web.SecurityFilterChain

/**
 * Stateless OAuth2 resource server. The public endpoints (service info, the
 * whoami status probe, and sign-up) are open; every other endpoint requires
 * either a valid Keycloak-issued JWT or the admin API token (see
 * [AdminApiTokenAuthenticationFilter]). The OpenAPI docs are permitted so the
 * frontend client codegen (generateOpenApiDocs) can fetch the spec.
 */
@Configuration
@EnableWebSecurity
class SecurityConfig(
    private val jwtAuthenticationConverter: SolidblocksJwtAuthenticationConverter,
    private val adminApiTokenAuthenticationFilter: AdminApiTokenAuthenticationFilter,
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
                    .requestMatchers("/api/v1/admin/**")
                    .hasRole("ADMIN")
                    .anyRequest()
                    .authenticated()
            }.oauth2ResourceServer { resourceServer ->
                resourceServer.jwt { it.jwtAuthenticationConverter(jwtAuthenticationConverter) }
            }.addFilterBefore(adminApiTokenAuthenticationFilter, BearerTokenAuthenticationFilter::class.java)
        return http.build()
    }
}
