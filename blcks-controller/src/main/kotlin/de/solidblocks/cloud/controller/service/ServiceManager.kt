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
import de.solidblocks.cloud.controller.service.model.DeploymentHealthContext
import de.solidblocks.cloud.controller.service.model.DeploymentPlacement
import de.solidblocks.cloud.controller.service.model.MetricChartDefinition
import de.solidblocks.cloud.controller.service.model.ServiceConnectPort
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceLinkVariableGroup
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity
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

    /**
     * What the version being rolled out has to satisfy before it is rolled out, given [placement] -
     * the environment the rollout goes into and the provider of the machine it will use.
     *
     * Called before the pair and its machine are made, so a refusal here costs nothing.
     */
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

    /**
     * The secrets this type keeps for [serviceEnvironment], as the configuration it is handed
     * names them.
     *
     * One declaration, three readers: [beforeDeploy] mints the ones that are missing, a deployment
     * pins the generation of each of them (see `DeploymentSecretService`), and a rotation rotates
     * exactly this set. A type that lists a secret here and mints it elsewhere gets a deployment
     * that pins nothing for it, which then reads whichever generation is active - so this list is
     * the whole truth about what a pair of this type holds.
     *
     * Empty by default: a type with no secrets of its own - `java-spring`, which is configured
     * with the secrets of the services it links to - has nothing to declare.
     */
    fun secrets(
        serviceEnvironment: ServiceEnvironmentEntity,
        configuration: Map<String, Any>,
    ): List<SecretType<ServiceEnvironmentId>> = emptyList()

    /**
     * Runs when a deployment of [serviceEnvironment] is created, before anything is provisioned.
     * Where a type mints what its rollout needs and its clients then keep: the secrets scoped to
     * the pair, which a later rollout and a replacement machine both have to come up with again.
     *
     * Called by every deployment of the pair, so it has to be idempotent - only the first one has
     * anything to create. It runs inside the transaction that creates the deployment: a secret
     * minted here is there when the apply job reads it, and goes away with the deployment if the
     * create is rolled back.
     */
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

    /**
     * Runs once the service is soft-deleted and its domain assignments are gone; what the type
     * derived from those - a proxy's routes - is brought up to date here.
     */
    fun afterDelete(
        service: ServiceEntity,
        permissions: ResourcePermissions,
    ) {
    }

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

    /**
     * Whether a deployment of this type runs on a server of its own.
     *
     * True by default, and on purpose: a type that runs on a machine and forgot to say so is
     * refused a deployment it cannot fulfil, where the other default would let it deploy nothing
     * and report that it went well. A type that serves through shared infrastructure - `pages`,
     * out of its bucket through the ingress - overrides it.
     */
    val requiresServer: Boolean get() = true

    /**
     * Whether this type can say if what it deployed answers. Only a type that says so gets a
     * [de.solidblocks.cloud.backend.deployment.DeploymentHealthCheckJob], because a job that can
     * report nothing would run every few seconds to report nothing.
     */
    val supportsHealthCheck: Boolean get() = false

    /**
     * Whether the deployment [context] names answers right now. Only this type knows what a
     * healthy instance of it says, which is why the job asks here instead of probing a port it
     * guessed.
     *
     * [context] reaches the deployment's machine, so a probe can speak the protocol of the
     * service over a forwarded port. Report
     * [HealthStatus.unknown] for a deployment this type cannot say anything about, and let an
     * exception out for a probe that failed - the job records that as
     * [HealthStatus.unhealthy]. A machine that cannot be reached at all is not this type's
     * business: [DeploymentHealthContext] reports it, and the job records `unknown`.
     */
    fun healthCheck(context: DeploymentHealthContext): HealthStatus =
        throw UnsupportedOperationException("service type '$type' has no health check")

    val supportsTakeout: Boolean get() = false

    /**
     * Whether this type keeps secrets a tenant may rotate, which is what decides if the console
     * offers the action.
     *
     * A type that says so has its whole [secrets] list rotated at once, by `ServiceService`: the
     * rotation is the same work for every type - mint the next generation of each - and only the
     * list differs. A type with nothing in that list has nothing to rotate and says false.
     */
    val supportsSecretRotation: Boolean get() = false

    fun createTakeout(
        deployment: DeploymentEntity,
        zip: TakeoutZipSink,
        permissions: ResourcePermissions,
    ): Unit = throw UnsupportedOperationException("service type '$type' does not support takeouts")
}
