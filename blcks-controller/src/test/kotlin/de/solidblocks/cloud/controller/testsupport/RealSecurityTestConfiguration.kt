package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.cloud.backend.security.AdminApiConfig
import de.solidblocks.cloud.backend.security.AdminApiTokenAuthenticationFilter
import de.solidblocks.cloud.backend.security.AnsibleApiTokenAuthenticationFilter
import de.solidblocks.cloud.backend.security.SecurityConfig
import de.solidblocks.cloud.backend.security.SolidblocksJwtAuthenticationConverter
import de.solidblocks.cloud.backend.server.ServerService
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import

/**
 * Restores the application's real security for one test context.
 * [de.solidblocks.cloud.backend.BackendServiceTestConfiguration] excludes the security package and
 * its auto-configuration, so nothing here is a stand-in: this imports the production
 * [SecurityConfig] with its own rules, converter and decoder, and only the beans it depends on are
 * declared, because the component scan will not pick them up.
 *
 * Nothing about token validation is relaxed - the decoder still fetches keys, checks the signature,
 * the issuer and the audience. What makes it work without a keycloak is where the keys come from;
 * see [IntegrationAuth].
 */
@TestConfiguration
@Import(SecurityConfig::class, SolidblocksJwtAuthenticationConverter::class, AdminApiConfig::class)
class RealSecurityTestConfiguration {
    @Bean
    fun adminApiTokenAuthenticationFilter(adminApiToken: de.solidblocks.cloud.backend.security.AdminApiToken) =
        AdminApiTokenAuthenticationFilter(adminApiToken)

    @Bean
    fun ansibleApiTokenAuthenticationFilter(serverService: ServerService) = AnsibleApiTokenAuthenticationFilter(serverService)

    // Boot auto-registers every Filter bean with the servlet container; disabled so each filter
    // runs only inside the security chain (a plain registration runs first, and
    // SecurityContextHolderFilter then discards the SecurityContext it established).
    @Bean
    fun adminApiTokenAuthenticationFilterRegistration(filter: AdminApiTokenAuthenticationFilter) =
        FilterRegistrationBean(filter).apply { isEnabled = false }

    @Bean
    fun ansibleApiTokenAuthenticationFilterRegistration(filter: AnsibleApiTokenAuthenticationFilter) =
        FilterRegistrationBean(filter).apply { isEnabled = false }
}
