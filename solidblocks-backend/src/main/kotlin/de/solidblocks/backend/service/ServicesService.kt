package de.solidblocks.backend.service

import de.solidblocks.backend.error.ErrorMessage
import de.solidblocks.backend.error.ValidationErrorsException
import de.solidblocks.backend.resourcegroup.ResourceGroupService
import de.solidblocks.model.entities.ServiceId
import de.solidblocks.model.entities.TenantId
import de.solidblocks.model.resources.ResourcePermissions
import de.solidblocks.model.services.ServiceEntity
import de.solidblocks.model.services.ServicesRepository
import org.springframework.stereotype.Service

/** Owns the `Service` entity; the only code that talks to [ServicesRepository]. */
@Service
class ServicesService(
    private val servicesRepository: ServicesRepository,
    private val resourceGroupService: ResourceGroupService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
) {
    fun createFromWizard(
        tenant: TenantId,
        type: String,
        name: String,
        configuration: Map<String, Any>,
        links: List<ServiceId>,
        permissions: ResourcePermissions,
    ): ServiceEntity {
        val manager = requireManager(type)
        throwOnValidationErrors(manager.validateOnCreate(name, configuration))

        val resourceGroup =
            resourceGroupService.getDefault(tenant, permissions)
                ?: throw IllegalStateException("tenant ${tenant.uuid} has no default resource group")
        val service = servicesRepository.create(resourceGroup.id, name, type, permissions, configuration)
        applyLinks(service.id, links, permissions)
        return servicesRepository.get(service.id, permissions)!!
    }

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<ServiceEntity> = servicesRepository.list(tenant, permissions)

    /** The services a service of [type] may link to (see [ServiceManager.linkableServices]). */
    fun linkableServices(
        tenant: TenantId,
        type: String,
        permissions: ResourcePermissions,
    ): List<ServiceEntity> = requireManager(type).linkableServices(list(tenant, permissions))

    fun get(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): ServiceEntity? = servicesRepository.get(id, permissions)

    fun getConfiguration(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): Map<String, Any>? = servicesRepository.getConfiguration(id, permissions)

    fun update(
        id: ServiceId,
        name: String,
        permissions: ResourcePermissions,
    ): ServiceEntity? = servicesRepository.update(id, name, permissions)

    fun update(
        id: ServiceId,
        name: String,
        configuration: Map<String, Any>,
        links: List<ServiceId>?,
        permissions: ResourcePermissions,
    ): ServiceEntity? {
        val existing = servicesRepository.get(id, permissions) ?: return null
        val manager = requireManager(existing.type)
        throwOnValidationErrors(manager.validateOnUpdate(existing, name, configuration))

        // Validate links against the current id before creating a new version, so an invalid link
        // does not leave behind an orphaned version row.
        val distinctLinks = links?.distinct()
        if (distinctLinks != null) {
            validateLinks(id, distinctLinks, permissions)
        }

        val updated = servicesRepository.update(id, name, configuration, permissions) ?: return null
        if (distinctLinks == null) {
            return updated
        }
        // update created a new version row, so links are applied to the new id.
        servicesRepository.setLinks(updated.id, distinctLinks)
        return servicesRepository.get(updated.id, permissions)
    }

    /**
     * Soft-deletes the service, unless another (non-deleted) service still links to it — in that
     * case an unbound (field-less) validation error naming the linking services is raised. Returns
     * false when the service does not exist.
     */
    fun delete(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): Boolean {
        val service = servicesRepository.get(id, permissions) ?: return false

        val referencing = servicesRepository.servicesLinkingTo(id, permissions)
        if (referencing.isNotEmpty()) {
            val names = referencing.joinToString(", ") { it.name.name }
            throw ValidationErrorsException(
                listOf(
                    ErrorMessage(
                        "SERVICE_LINKED",
                        "",
                        "service '${service.name.name}' cannot be deleted because it is linked by: $names",
                    ),
                ),
            )
        }

        return servicesRepository.markDeleted(id, permissions)
    }

    fun validateWizardStep(
        type: String,
        stepId: String,
        attributes: Map<String, Any>,
    ) {
        val manager = requireManager(type)
        throwOnValidationErrors(manager.validateStep(stepId, attributes))
    }

    /**
     * Validates and replaces the set of services [source] links to. Rejects self-links, unknown
     * targets, and any link that would introduce a circular dependency (the target can already reach
     * [source] through existing links).
     */
    private fun applyLinks(
        source: ServiceId,
        targets: List<ServiceId>,
        permissions: ResourcePermissions,
    ) {
        val distinct = targets.distinct()
        validateLinks(source, distinct, permissions)
        servicesRepository.setLinks(source, distinct)
    }

    private fun validateLinks(
        source: ServiceId,
        targets: List<ServiceId>,
        permissions: ResourcePermissions,
    ) {
        val distinct = targets.distinct()
        val errors = mutableListOf<ErrorMessage>()

        if (source in distinct) {
            errors.add(ErrorMessage("SELF_LINK", "links", "a service cannot link to itself"))
        }
        distinct.filter { it != source }.forEach { target ->
            if (servicesRepository.get(target, permissions) == null) {
                errors.add(ErrorMessage("UNKNOWN_LINK", "links", "linked service '${target.uuid}' does not exist"))
            } else if (canReach(target, source)) {
                errors.add(
                    ErrorMessage(
                        "CIRCULAR_LINK",
                        "links",
                        "linking to service '${target.uuid}' would create a circular dependency",
                    ),
                )
            }
        }

        throwOnValidationErrors(errors)
    }

    /** Whether [target] is reachable from [from] by following existing links (depth-first). */
    private fun canReach(
        from: ServiceId,
        target: ServiceId,
    ): Boolean {
        val visited = mutableSetOf<ServiceId>()
        val stack = ArrayDeque<ServiceId>()
        stack.addLast(from)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (current == target) {
                return true
            }
            if (visited.add(current)) {
                servicesRepository.linkedServiceIds(current).forEach(stack::addLast)
            }
        }
        return false
    }

    private fun requireManager(type: String): ServiceManager =
        serviceManagerRegistry.byType(type)
            ?: throw ValidationErrorsException(
                listOf(ErrorMessage("UNKNOWN_TYPE", "type", "unknown service type '$type'")),
            )

    private fun throwOnValidationErrors(errors: List<ErrorMessage>) {
        if (errors.isNotEmpty()) {
            throw ValidationErrorsException(errors)
        }
    }
}
