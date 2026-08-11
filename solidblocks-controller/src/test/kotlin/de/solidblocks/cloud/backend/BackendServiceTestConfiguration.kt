package de.solidblocks.cloud.backend

import de.solidblocks.caddy.CaddyManager
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.jobs.JobsContextConfiguration
import de.solidblocks.cloud.model.ModelConfiguration
import de.solidblocks.core.CoreConfiguration
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.keycloak.KeycloakProperties
import de.solidblocks.provider.ansible.AnsibleProviderConfiguration
import de.solidblocks.provider.libvirt.LibvirtConfiguration
import de.solidblocks.s3.S3Properties
import de.solidblocks.s3.storage.S3StorageBackend
import de.solidblocks.victorialogs.VictoriaLogsManager
import org.mockito.Mockito.mock
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.actuate.autoconfigure.security.servlet.ManagementWebSecurityAutoConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.autoconfigure.security.oauth2.resource.servlet.OAuth2ResourceServerAutoConfiguration
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.FilterType
import org.springframework.context.annotation.Import

@SpringBootConfiguration
// bound (not a manual @Bean) so contexts that additionally import S3Configuration
// (which enables the same binding) end up with a single S3Properties bean
@EnableConfigurationProperties(S3Properties::class)
@EnableAutoConfiguration(
    exclude = [
        // needs an HttpSecurity bean, which the excluded security package would provide
        ManagementWebSecurityAutoConfiguration::class,
        SecurityAutoConfiguration::class,
        SecurityFilterAutoConfiguration::class,
        UserDetailsServiceAutoConfiguration::class,
        OAuth2ResourceServerAutoConfiguration::class,
    ],
)
@Import(
    LibvirtConfiguration::class,
    AnsibleProviderConfiguration::class,
    ModelConfiguration::class,
    CoreConfiguration::class,
    JobsContextConfiguration::class,
    JobManager::class,
)
@ComponentScan(
    basePackages = ["de.solidblocks.cloud.backend"],
    excludeFilters = [
        // The security package needs the jwk-set-uri property and the real Keycloak
        // wiring; tests exercise services directly and never go through the filter chain.
        ComponentScan.Filter(
            type = FilterType.REGEX,
            pattern = ["de\\.solidblocks\\.cloud\\.backend\\.security\\..*"],
        ),
        // The application classes would recursively scan/import the full app
        // (SecurityConfig, KeycloakConfig, LibvirtConfiguration, ...).
        ComponentScan.Filter(
            type = FilterType.ASSIGNABLE_TYPE,
            classes = [SolidblocksBackendApplication::class, SolidblocksApplicationConfiguration::class],
        ),
        // A plain @ComponentScan does not apply Boot's TypeExcludeFilter, so without this
        // every test's nested @TestConfiguration would land in every other test's context.
        ComponentScan.Filter(
            type = FilterType.ANNOTATION,
            classes = [TestConfiguration::class],
        ),
    ],
)
class BackendServiceTestConfiguration {
    @Bean
    fun keycloakManager(): KeycloakManager = mock()

    // external systems are mocked by default; tests that need a real one override this bean
    @Bean
    fun caddyManager(): CaddyManager = mock()

    // the log store is an external system like the others. Mockito answers the stats
    // query with an empty list, which is exactly a page that has served nothing, so the
    // metrics tests need no stubbing for that case; PageMetricsServiceTest drives the
    // real manager against a local http server instead
    @Bean
    fun victoriaLogsManager(): VictoriaLogsManager = mock()

    // page bucket data lives on disk behind this backend; the wipe tests only verify the calls
    @Bean
    fun s3StorageBackend(): S3StorageBackend = mock()

    // static stand-in for the KeycloakConfig-bound properties the tests never connect to
    @Bean
    fun keycloakProperties(): KeycloakProperties =
        KeycloakProperties(
            serverUrl = "http://localhost:8081",
            realm = "blcks",
            clientId = "blcks-frontend",
            appRedirectUri = "http://localhost:4200",
            admin = KeycloakProperties.Admin("master", "admin-cli", "admin", "admin"),
        )
}
