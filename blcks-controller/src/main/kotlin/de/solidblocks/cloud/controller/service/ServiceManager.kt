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

    /**
     * What the version being deployed has to satisfy, given [placement]: the environment it goes
     * into and the provider of the server it will use. Called before the pair and the server are
     * made, so a refusal costs nothing.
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
     * The secrets this type keeps for [serviceEnvironment], as its configuration names them.
     *
     * One declaration, three readers: [beforeDeploy] mints what is missing, a deployment pins each
     * generation (see `DeploymentSecretService`), and a rotation rotates this set. A secret minted
     * outside this list is pinned by nothing and reads whichever generation is active.
     *
     * Empty by default, for a type with no secrets of its own such as `java-spring`.
     */
    fun secrets(
        serviceEnvironment: ServiceEnvironmentEntity,
        configuration: Map<String, Any>,
    ): List<SecretType<ServiceEnvironmentId>> = emptyList()

    /**
     * Runs when a deployment of [serviceEnvironment] is created, before anything is provisioned.
     * Where a type mints the secrets scoped to the pair, which a later deployment and a
     * replacement server have to come up with again.
     *
     * Every deployment of the pair calls it, so it has to be idempotent. It runs inside the
     * transaction that creates the deployment, so a secret minted here is there for the apply job
     * and goes away with a rolled-back create.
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
     * Runs once the service is soft-deleted and its domain assignments are gone. What the type
     * derived from those, a proxy's routes for example, is brought up to date here.
     */
    fun afterDelete(
        service: ServiceEntity,
        permissions: ResourcePermissions,
    ) {
    }

    /**
     * Whether [deployment] may be recorded as deleted once its resources are taken down; see
     * [DeletionDecision]. Asked by the destroy job after a removal that went through
     * and before the deployment is marked deleted, which is what starts the destroy of its
     * machine and the volume the data lives on.
     *
     * A type whose removal secures data answers here whether it really did, from a source of its
     * own rather than from the run's exit code: a database confirms its final backup in the
     * repository. A hold fails the run, is written to the activity log, and is asked again on the
     * next run of the destroy job. [DeletionDecision.Proceed] by default: a type that keeps no
     * data has nothing to confirm.
     */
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

    /**
     * What an upload for [type], named [filename], holds: read from [content] once, when the
     * artifact is stored, and kept on its row so no later reader opens the blob for it. Null when
     * the type records nothing. Refuses the upload by throwing [IllegalArgumentException] with a
     * message the uploader is shown.
     */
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

    /**
     * The ports this service exports to a connect tunnel. Empty by default, so a type opts in: one
     * that serves through the ingress, `pages` for example, has nothing to forward to.
     */
    fun connectPorts(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ServiceConnectPort> = emptyList()

    /**
     * The charts this type adds to a deployment's metrics tab, beside the ones every server has.
     *
     * [configuration] is the configuration of the deployment the charts are read for, at the
     * version that deployment pinned, so a type whose readings depend on a setting can answer for
     * the deployment in hand - a chart nothing fills is worse than no chart. Null asks what the
     * type offers in general, which is what the type-wide endpoint has to answer: it names no
     * deployment. A type whose charts do not depend on a setting ignores it.
     */
    fun metricCharts(configuration: Map<String, Any>?): List<MetricChartDefinition> = emptyList()

    fun metricRanges(): List<MetricsRange> = MetricsRange.entries

    /**
     * Whether a deployment of this type runs on a server of its own. True by default: a type that
     * needs a server and forgot to say so is refused, where the other default would deploy nothing
     * and report success. A type on shared infrastructure, `pages` for example, overrides it.
     */
    val requiresServer: Boolean get() = true

    /**
     * Whether this type can say if what it deployed answers. Only a type that says so gets a
     * [de.solidblocks.cloud.backend.deployment.DeploymentHealthCheckJob].
     */
    val supportsHealthCheck: Boolean get() = false

    /**
     * Whether the deployment [context] names answers now. Only this type knows what a healthy
     * instance says, so the job asks here rather than probe a guessed port.
     *
     * [context] reaches the deployment's server, so a probe can speak the service's protocol over
     * a forwarded port. Report [HealthStatus.unknown] for a deployment this type cannot judge, and
     * let an exception out for a failed probe, which the job records as [HealthStatus.unhealthy].
     * An unreachable server is reported by [DeploymentHealthContext] instead.
     */
    fun healthCheck(context: DeploymentHealthContext): HealthStatus =
        throw UnsupportedOperationException("service type '$type' has no health check")

    val supportsTakeout: Boolean get() = false

    /**
     * Whether this type keeps secrets a tenant may rotate, which decides if the console offers the
     * action. `ServiceService` rotates the whole [secrets] list at once, so only that list differs
     * between types.
     */
    val supportsSecretRotation: Boolean get() = false

    fun createTakeout(
        deployment: DeploymentEntity,
        zip: TakeoutZipSink,
        permissions: ResourcePermissions,
    ): Unit = throw UnsupportedOperationException("service type '$type' does not support takeouts")
}
