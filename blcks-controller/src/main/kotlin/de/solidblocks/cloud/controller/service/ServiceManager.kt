package de.solidblocks.cloud.controller.service

import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogMessage
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.takeout.TakeoutZipSink
import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.ServiceConnectPort
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceLinkVariableGroup
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity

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
    ): List<ErrorMessage> = emptyList()

    fun afterCreate(
        service: ServiceEntity,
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

    fun referencedServices(configuration: Map<String, Any>): List<ServiceId> = emptyList()

    fun linkVariableGroups(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ServiceLinkVariableGroup> = emptyList()

    fun linkVariableValues(
        deployment: DeploymentEntity,
        configuration: Map<String, Any>,
    ): Map<String, Map<String, String>> = emptyMap()

    /**
     * The ports this service exports to a connect tunnel.
     *
     * Empty by default, so a type opts in rather than out: a type that serves through the ingress
     * rather than on a machine of its own - `pages` - has nothing to forward to, and connecting to
     * it should say so instead of opening a tunnel to nothing.
     */
    fun connectPorts(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ServiceConnectPort> = emptyList()

    fun metricCharts(): List<MetricChartDefinition> = emptyList()

    fun metricRanges(): List<MetricsRange> = MetricsRange.entries

    val supportsTakeout: Boolean get() = false

    fun createTakeout(
        deployment: DeploymentEntity,
        zip: TakeoutZipSink,
        permissions: ResourcePermissions,
    ): Unit = throw UnsupportedOperationException("service type '$type' does not support takeouts")
}
