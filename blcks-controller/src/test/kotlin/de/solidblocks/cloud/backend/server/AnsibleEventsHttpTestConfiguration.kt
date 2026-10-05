package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.security.ServerApiTokenAuthenticationFilter
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter

@TestConfiguration
@EnableWebSecurity
class AnsibleEventsHttpTestConfiguration {
    @Bean
    fun serverApiTokenAuthenticationFilter(serverService: ServerService) = ServerApiTokenAuthenticationFilter(serverService)

    @Bean
    fun serverApiTokenAuthenticationFilterRegistration(filter: ServerApiTokenAuthenticationFilter) =
        FilterRegistrationBean(filter).apply { isEnabled = false }

    @Bean
    fun testSecurityFilterChain(
        http: HttpSecurity,
        serverApiTokenAuthenticationFilter: ServerApiTokenAuthenticationFilter,
    ): SecurityFilterChain {
        http
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                it
                    .requestMatchers(HttpMethod.POST, ServerApiTokenAuthenticationFilter.EVENTS_PATH)
                    .hasRole("SERVER")
                    .anyRequest()
                    .permitAll()
            }.addFilterBefore(serverApiTokenAuthenticationFilter, AnonymousAuthenticationFilter::class.java)
        return http.build()
    }
}
