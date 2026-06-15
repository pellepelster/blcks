package de.solidblocks.backend.security

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain

/**
 * Stateless OAuth2 resource server. The public endpoints (service info, the
 * whoami status probe, and sign-up) are open; every other endpoint requires a
 * valid Keycloak-issued JWT. The OpenAPI docs are permitted so the frontend
 * client codegen (generateOpenApiDocs) can fetch the spec.
 */
@Configuration
@EnableWebSecurity
class SecurityConfig(
    private val jwtAuthenticationConverter: SolidblocksJwtAuthenticationConverter,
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
                    .anyRequest()
                    .authenticated()
            }.oauth2ResourceServer { resourceServer ->
                resourceServer.jwt { it.jwtAuthenticationConverter(jwtAuthenticationConverter) }
            }
        return http.build()
    }
}
