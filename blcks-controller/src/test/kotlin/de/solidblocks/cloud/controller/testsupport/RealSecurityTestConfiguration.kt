package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.cloud.backend.security.AdminApiConfig
import de.solidblocks.cloud.backend.security.AdminApiTokenAuthenticationFilter
import de.solidblocks.cloud.backend.security.PrincipalTypeConfiguration
import de.solidblocks.cloud.backend.security.SecurityConfig
import de.solidblocks.cloud.backend.security.ServerApiTokenAuthenticationFilter
import de.solidblocks.cloud.backend.security.SolidblocksJwtAuthenticationConverter
import de.solidblocks.cloud.backend.server.ServerService
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import

/**
 * Restores the application's real security for one test context.
 * [de.solidblocks.cloud.backend.BackendServiceTestConfiguration] excludes the security package, so
 * this imports the production [SecurityConfig] with its own rules, converter and decoder, and
 * declares the beans the component scan will not pick up.
 *
 * Token validation is not relaxed: the decoder fetches keys and checks signature, issuer and
 * audience. Only where the keys come from differs; see [IntegrationAuth].
 */
@TestConfiguration
@Import(
    SecurityConfig::class,
    SolidblocksJwtAuthenticationConverter::class,
    AdminApiConfig::class,
    PrincipalTypeConfiguration::class,
)
class RealSecurityTestConfiguration {
    @Bean
    fun adminApiTokenAuthenticationFilter(adminApiToken: de.solidblocks.cloud.backend.security.AdminApiToken) =
        AdminApiTokenAuthenticationFilter(adminApiToken)

    @Bean
    fun serverApiTokenAuthenticationFilter(serverService: ServerService) = ServerApiTokenAuthenticationFilter(serverService)

    // Boot auto-registers every Filter bean with the servlet container; disabled so each filter
    // runs only inside the security chain (a plain registration runs first, and
    // SecurityContextHolderFilter then discards the SecurityContext it established).
    @Bean
    fun adminApiTokenAuthenticationFilterRegistration(filter: AdminApiTokenAuthenticationFilter) =
        FilterRegistrationBean(filter).apply { isEnabled = false }

    @Bean
    fun serverApiTokenAuthenticationFilterRegistration(filter: ServerApiTokenAuthenticationFilter) =
        FilterRegistrationBean(filter).apply { isEnabled = false }
}
