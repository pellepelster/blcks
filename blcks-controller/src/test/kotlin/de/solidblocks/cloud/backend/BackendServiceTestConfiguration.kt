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
@EnableConfigurationProperties(S3Properties::class, KeycloakProperties::class, VictoriaLogsProperties::class)
@EnableAutoConfiguration(
    exclude = [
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
        ComponentScan.Filter(
            type = FilterType.REGEX,
            pattern = ["de\\.solidblocks\\.cloud\\.backend\\.security\\..*"],
        ),
        ComponentScan.Filter(
            type = FilterType.ASSIGNABLE_TYPE,
            classes = [SolidblocksBackendApplication::class, SolidblocksApplicationConfiguration::class],
        ),
        ComponentScan.Filter(
            type = FilterType.ANNOTATION,
            classes = [TestConfiguration::class],
        ),
    ],
)
class BackendServiceTestConfiguration {
    @Bean
    fun jobsBeforeSchemaCleanup(jobManager: JobManager) = BeforeSchemaCleanup { jobManager.cancelAndRemoveAllJobs() }

    @Bean
    fun controllerVersion() = ControllerVersion(ControllerVersion.DEV)

    @Bean
    fun keycloakManager(): KeycloakManager {
        val manager: KeycloakManager = mock()
        `when`(manager.what).thenReturn("keycloak")
        `when`(manager.stage).thenReturn(TenantDeletionStages.KEYCLOAK)
        `when`(manager.isDeleted(anyTenantDeletionTarget())).thenReturn(true)
        return manager
    }

    private fun anyTenantDeletionTarget(): TenantDeletionTarget =
        any(TenantDeletionTarget::class.java)
            ?: TenantDeletionTarget(TenantId(UUID.randomUUID()), TenantResourceId("unused"), TenantName("unused"))

    @Bean
    fun caddyManager(): CaddyManager = mock()

    @Bean
    fun victoriaLogsManager(): VictoriaLogsManager = mock()

    @Bean
    fun victoriaMetricsManager(): VictoriaMetricsManager = mock()

    @Bean
    fun logsTokenMinter(properties: VictoriaLogsProperties): LogsTokenMinter = LogsTokenMinter(properties.signingKey)

    @Bean
    fun s3StorageBackend(): S3StorageBackend = mock()

    @Bean
    fun tenantStorageManager(): TenantStorageManager =
        spy(TenantStorageManager(FilesystemBinaryStorage(Files.createTempDirectory("tenant-storage-test"))))
}
