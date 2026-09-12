package de.solidblocks.cloud.backend

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.caddy.CaddyManager
import de.solidblocks.cloud.backend.info.ControllerVersion
import de.solidblocks.cloud.backend.s3.TenantStorageManager
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.jobs.JobsContextConfiguration
import de.solidblocks.cloud.model.ModelConfiguration
import de.solidblocks.cloud.model.extension.BeforeSchemaCleanup
import de.solidblocks.core.CoreConfiguration
import de.solidblocks.core.tenant.TenantDeletionStages
import de.solidblocks.core.tenant.TenantDeletionTarget
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.keycloak.KeycloakProperties
import de.solidblocks.provisioner.ansible.AnsibleProviderConfiguration
import de.solidblocks.provisioner.libvirt.LibvirtConfiguration
import de.solidblocks.provisioner.postgresql.PostgresqlProvisionerConfiguration
import de.solidblocks.s3.S3Properties
import de.solidblocks.s3.storage.S3StorageBackend
import de.solidblocks.storage.FilesystemBinaryStorage
import de.solidblocks.victorialogs.LogsTokenMinter
import de.solidblocks.victorialogs.VictoriaLogsManager
import de.solidblocks.victorialogs.VictoriaLogsProperties
import de.solidblocks.victorialogs.VictoriaMetricsManager
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.spy
import org.mockito.Mockito.`when`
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
import java.nio.file.Files
import java.util.UUID

@SpringBootConfiguration
// bound (not a manual @Bean) so contexts that additionally import S3Configuration
// (which enables the same binding) end up with a single S3Properties bean
// keycloak.* is bound from application.yml the way KeycloakConfig binds it; a hand-made
// bean would be JavaBean-bound instead, which an immutable properties class rejects
@EnableConfigurationProperties(S3Properties::class, KeycloakProperties::class, VictoriaLogsProperties::class)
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
    PostgresqlProvisionerConfiguration::class,
    ModelConfiguration::class,
    CoreConfiguration::class,
    JobsContextConfiguration::class,
    JobManager::class,
)
@ComponentScan(
    basePackages = ["de.solidblocks.cloud.backend", "de.solidblocks.cloud.controller"],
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
    /**
     * Stops this context's jobs before the testbed empties the schema, so before every test and
     * after the last one of a class.
     *
     * A backend context is a writer of its own: its scheduler runs jobs for every entity the
     * database holds, including what an earlier run left behind. Left running, they write into a
     * schema being emptied, which fails the wipe, and a failed wipe rolls itself back and leaves
     * the next run the same populated database. See [BeforeSchemaCleanup].
     */
    @Bean
    fun jobsBeforeSchemaCleanup(jobManager: JobManager) = BeforeSchemaCleanup { jobManager.cancelAndRemoveAllJobs() }

    // The application configuration that declares it is excluded above; the info controller
    // that the scan brings in still asks for one. What an unstamped build reports, see [ControllerVersion].
    @Bean
    fun controllerVersion() = ControllerVersion(ControllerVersion.DEV)

    @Bean
    fun keycloakManager(): KeycloakManager {
        val manager: KeycloakManager = mock()
        // KeycloakManager is itself a TenantDeletionStep, and a mock answers every Boolean with
        // false and every string with null - a step called "null" at stage 0 that never finishes,
        // which would hold every tenant delete. The step is done unless a test stubs otherwise.
        `when`(manager.what).thenReturn("keycloak")
        `when`(manager.stage).thenReturn(TenantDeletionStages.KEYCLOAK)
        `when`(manager.isDeleted(anyTenantDeletionTarget())).thenReturn(true)
        return manager
    }

    /**
     * Mockito's any() registers the matcher and returns null, which Kotlin rejects for a
     * non-null parameter; the elvis hands the compiler an instance that is never used.
     */
    private fun anyTenantDeletionTarget(): TenantDeletionTarget =
        any(TenantDeletionTarget::class.java)
            ?: TenantDeletionTarget(TenantId(UUID.randomUUID()), TenantResourceId("unused"), TenantName("unused"))

    // external systems are mocked by default; tests that need a real one override this bean
    @Bean
    fun caddyManager(): CaddyManager = mock()

    // the log store is an external system like the others. Mockito answers the stats
    // query with an empty list, which is exactly a page that has served nothing, so the
    // metrics tests need no stubbing for that case; PageMetricsServiceTest drives the
    // real manager against a local http server instead
    @Bean
    fun victoriaLogsManager(): VictoriaLogsManager = mock()

    // the metric store, mocked for the same reason. Mockito answers a range query with an empty
    // list, which is exactly a machine that has reported nothing - the state the metrics tab has
    // to render anyway, so nothing has to stub it
    @Bean
    fun victoriaMetricsManager(): VictoriaMetricsManager = mock()

    // the real one: with no key configured it signs with an ephemeral key, and a test
    // that hands one over - the hetzner integration test - gets tokens the store accepts
    @Bean
    fun logsTokenMinter(properties: VictoriaLogsProperties): LogsTokenMinter = LogsTokenMinter(properties.signingKey)

    // page bucket data lives on disk behind this backend; the wipe tests only verify the calls
    @Bean
    fun s3StorageBackend(): S3StorageBackend = mock()

    // A spy over a real manager pointed at a throwaway store, rather than a mock: it reports
    // the real system name and really succeeds (there is nothing to delete), where an unstubbed
    // mock would answer false and read as a failed wipe. The wipe tests still verify its calls
    // and stub a failure.
    @Bean
    fun tenantStorageManager(): TenantStorageManager =
        spy(TenantStorageManager(FilesystemBinaryStorage(Files.createTempDirectory("tenant-storage-test"))))
}
