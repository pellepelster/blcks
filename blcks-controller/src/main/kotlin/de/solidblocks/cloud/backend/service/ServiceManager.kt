package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogMessage
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceLinkVariableGroup
import de.solidblocks.cloud.backend.takeout.TakeoutZipSink
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity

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

    fun createResourceGroup(deployment: DeploymentEntity): ResourceGroup = ResourceGroup(ModelConstants.resourceGroupName(deployment))

    /**
     * The configuration a new service starts with, given what the create dialog posted: a manager
     * can seed attributes the wizard does not ask for, so a service is usable before its editor
     * has ever been opened. An attribute the caller supplied is never overwritten, and the result
     * is what gets validated, stored and handed to [afterCreate].
     */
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
     * Whether the service can be deployed as [configuration] describes it - the version the
     * deployment would pin, not necessarily the newest. A manager states here what a service needs
     * before it can run at all (java-spring: something to run); returned messages abort the
     * deployment, so nothing is created that could only fail on the machine.
     */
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
     * The artifacts [configuration] references, empty for a type that has none.
     *
     * Called when a configuration version is written, so the reference can be recorded as a row a
     * foreign key can hold - which json key holds an artifact is this type's business, and nothing
     * below the manager can know it. That link is what stops an artifact being deleted while a
     * version still names it, and it is why a deployment needs no artifact of its own: the version
     * it pins already determines one.
     */
    fun referencedArtifacts(configuration: Map<String, Any>): List<ArtifactId> = emptyList()

    /**
     * The services [configuration] links to, empty for a type that links to none.
     *
     * Called when a configuration version is written, for the same reason as [referencedArtifacts]:
     * the link is recorded as a row a foreign key can hold, which is what stops a linked service
     * being deleted and keeps a link inside one tenant.
     */
    fun referencedServices(configuration: Map<String, Any>): List<ServiceId> = emptyList()

    /**
     * The variable groups a link to a service of this type can export, given its configuration -
     * the declaration the link dialog shows, with no values in it. A type nothing can link to
     * offers none.
     */
    fun linkVariableGroups(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<ServiceLinkVariableGroup> = emptyList()

    /**
     * The values of those groups for one deployment of this service, keyed by group id and then by
     * the bare variable name [linkVariableGroups] declared. Read at apply time, because a host is
     * only knowable once the deployment's machine exists; a value that cannot be resolved is
     * reported by throwing, so the linking service is not started with half its environment.
     */
    fun linkVariableValues(
        deployment: DeploymentEntity,
        configuration: Map<String, Any>,
    ): Map<String, Map<String, String>> = emptyMap()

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
