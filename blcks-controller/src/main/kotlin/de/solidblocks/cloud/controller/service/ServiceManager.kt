package de.solidblocks.cloud.controller.service

import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogMessage
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.takeout.TakeoutZipSink
import de.solidblocks.cloud.controller.jobs.DeletionDecision
import de.solidblocks.cloud.controller.service.model.DeploymentHealthContext
import de.solidblocks.cloud.controller.service.model.DeploymentPlacement
import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.ServiceConnectPort
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceLinkVariableGroup
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.artifacts.ArtifactInspection
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity
import de.solidblocks.cloud.model.services.ServiceEntity
import java.io.InputStream

interface ServiceManager {
    val type: String

    val frontendConfiguration: ServiceFrontendConfiguration

    fun createResourceGroup(deployment: DeploymentEntity): ResourceGroup = ResourceGroup(ModelConstants.resourceGroupName(deployment))

    fun defaultConfiguration(configuration: Map<String, Any>): Map<String, Any> = configuration

    fun validateOnCreate(
        tenant: TenantEntityReference,
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> = emptyList()

    fun validateOnUpdate(
        existing: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> = emptyList()

    fun validateOnDeploy(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        placement: DeploymentPlacement,
    ): List<ErrorMessage> = emptyList()

    fun afterCreate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
    }

    fun secrets(
        serviceEnvironment: ServiceEnvironmentEntity,
        configuration: Map<String, Any>,
    ): List<SecretType<ServiceEnvironmentId>> = emptyList()

    fun beforeDeploy(
        serviceEnvironment: ServiceEnvironmentEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
    }

    fun afterDeploy(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
    }

    fun afterUpdate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): List<ActivityLogMessage> = emptyList()

    fun afterDelete(
        service: ServiceEntity,
        permissions: ResourcePermissions,
    ) {
    }

    fun deletionHold(deployment: DeploymentEntity): DeletionDecision = DeletionDecision.Proceed

    fun validateStep(
        stepId: String,
        attributes: Map<String, Any>,
    ): List<ErrorMessage> = emptyList()

    fun configuration(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): Map<String, Any> = configuration

    fun referencedArtifacts(configuration: Map<String, Any>): List<ArtifactId> = emptyList()

    fun inspectArtifact(
        type: ArtifactType<*>,
        filename: String,
        content: InputStream,
    ): ArtifactInspection? = null

    fun referencedServices(configuration: Map<String, Any>): List<ServiceId> = emptyList()

    fun linkVariableGroups(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ServiceLinkVariableGroup> = emptyList()

    fun linkVariableValues(
        deployment: DeploymentEntity,
        configuration: Map<String, Any>,
    ): Map<String, Map<String, String>> = emptyMap()

    fun connectPorts(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ServiceConnectPort> = emptyList()

    fun metricCharts(configuration: Map<String, Any>?): List<MetricChartDefinition> = emptyList()

    fun metricRanges(): List<MetricsRange> = MetricsRange.entries

    val requiresServer: Boolean get() = true

    val supportsHealthCheck: Boolean get() = false

    fun healthCheck(context: DeploymentHealthContext): HealthStatus =
        throw UnsupportedOperationException("service type '$type' has no health check")

    val supportsTakeout: Boolean get() = false

    val supportsSecretRotation: Boolean get() = false

    fun createTakeout(
        deployment: DeploymentEntity,
        zip: TakeoutZipSink,
        permissions: ResourcePermissions,
    ): Unit = throw UnsupportedOperationException("service type '$type' does not support takeouts")
}
