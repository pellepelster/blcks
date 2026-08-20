package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.cloud.backend.log.ActivityLogMessage
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.takeout.TakeoutZipSink
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.tenants.TenantEntityReference

interface ServiceManager {
    /** Identifies the service type this manager handles (e.g. `docker`, `postgresql`). */
    val type: String

    /**
     * The wizard and editor definition the console renders for this type. A constant, so
     * implementations expose it as a property rather than rebuilding it per call - the
     * `valueOf`/`validate` helpers resolve an option by identity, which only holds if every
     * caller sees the same instance.
     */
    val frontendConfiguration: ServiceFrontendConfiguration

    fun validateOnCreate(
        tenant: TenantEntityReference,
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> = emptyList()

    fun validateOnUpdate(
        existing: ServiceEntity,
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

    /**
     * Called after a service of this type was updated, within the updating transaction -
     * a failing hook rolls the update back. [permissions] are the updating caller's.
     *
     * The returned messages are written as sub-entries of the update's activity log entry -
     * a manager does not log them itself, so an update that rolls back logs nothing.
     */
    fun afterUpdate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): List<ActivityLogMessage> = emptyList()

    fun validateStep(
        stepId: String,
        attributes: Map<String, Any>,
    ): List<ErrorMessage> = emptyList()

    /**
     * The configuration handed out for [service]: managers can overlay attributes whose
     * truth lives outside the stored configuration json (e.g. connections kept on the
     * other entity's side), so editor reads always reflect the current state.
     */
    fun configuration(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): Map<String, Any> = configuration

    /**
     * The artifact a new deployment of [service] should pin, or null for a type that has none.
     * Pinning is what keeps a deployment resolving to the bytes it rolled out after a newer
     * generation is uploaded.
     */
    fun deploymentArtifact(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): ArtifactId? = null

    /** Whether this type can export its data; a takeout of a type that cannot is refused up front. */
    val supportsTakeout: Boolean get() = false

    /**
     * Writes everything this service holds for [deployment] into [zip], an archive the caller
     * has opened and will close. An implementation never sees a filesystem path: where the
     * archive lands is the caller's business, and it lands in the blob store.
     *
     * Runs on the takeout job, outside any transaction and with no request behind it, so
     * [permissions] are the admin permissions the job resolved the deployment with. Throwing
     * fails the takeout, and nothing half-written is published, so an implementation does not
     * have to clean up after itself.
     */
    fun createTakeout(
        deployment: DeploymentEntity,
        zip: TakeoutZipSink,
        permissions: ResourcePermissions,
    ): Unit = throw UnsupportedOperationException("service type '$type' does not support takeouts")
}
