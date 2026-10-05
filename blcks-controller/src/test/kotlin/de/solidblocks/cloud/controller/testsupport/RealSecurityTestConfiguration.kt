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

    @Bean
    fun adminApiTokenAuthenticationFilterRegistration(filter: AdminApiTokenAuthenticationFilter) =
        FilterRegistrationBean(filter).apply { isEnabled = false }

    @Bean
    fun serverApiTokenAuthenticationFilterRegistration(filter: ServerApiTokenAuthenticationFilter) =
        FilterRegistrationBean(filter).apply { isEnabled = false }
}
