package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.security.AnsibleApiTokenAuthenticationFilter
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter

/**
 * Minimal real-HTTP security setup for the ansible events endpoint.
 * [de.solidblocks.cloud.backend.BackendServiceTestConfiguration] excludes all security
 * auto-configuration and the security package; `@EnableWebSecurity` here restores the
 * FilterChainProxy and the `@AuthenticationPrincipal` resolver for this test's context
 * only, so the real per-server api-secret filter is exercised over HTTP.
 */
@TestConfiguration
@EnableWebSecurity
class AnsibleEventsHttpTestConfiguration {
    @Bean
    fun ansibleApiTokenAuthenticationFilter(serversService: ServersService) = AnsibleApiTokenAuthenticationFilter(serversService)

    // Boot auto-registers every Filter bean with the servlet container; disabled so the
    // filter only runs inside the security chain (a plain registration would run first,
    // and SecurityContextHolderFilter would discard its SecurityContext -> 403).
    @Bean
    fun ansibleApiTokenAuthenticationFilterRegistration(filter: AnsibleApiTokenAuthenticationFilter) =
        FilterRegistrationBean(filter).apply { isEnabled = false }

    @Bean
    fun testSecurityFilterChain(
        http: HttpSecurity,
        ansibleApiTokenAuthenticationFilter: AnsibleApiTokenAuthenticationFilter,
    ): SecurityFilterChain {
        http
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                it
                    .requestMatchers(HttpMethod.POST, AnsibleApiTokenAuthenticationFilter.EVENTS_PATH)
                    .hasRole("ANSIBLE")
                    .anyRequest()
                    .permitAll()
            }.addFilterBefore(ansibleApiTokenAuthenticationFilter, AnonymousAuthenticationFilter::class.java)
        return http.build()
    }
}
