package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.model.configuration.ConfigurationRepository
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceLink
import de.solidblocks.cloud.model.services.ServicesRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Owns the `Service` entity; the only code that talks to [ServicesRepository]. */
@Service
class ServicesService(
    private val servicesRepository: ServicesRepository,
    private val resourceGroupService: ResourceGroupService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
) {
    @Transactional
    fun createFromWizard(
        tenant: TenantId,
        type: String,
        name: String,
        configuration: Map<String, Any>,
        links: List<ServiceLink>,
        permissions: ResourcePermissions,
    ): ServiceEntity {
        val manager = requireManager(type)
        throwOnValidationErrors(manager.validateOnCreate(name, configuration))

        val resourceGroup =
            resourceGroupService.getDefault(tenant, permissions)
                ?: throw IllegalStateException("tenant ${tenant.uuid} has no default resource group")
        val service = servicesRepository.create(resourceGroup.id, name, type, permissions, configuration)
        applyLinks(service.id, type, links, permissions)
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

    /** The stored configuration versions of the service, oldest first, or null when it does not exist. */
    fun listConfigurationVersions(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): List<ConfigurationRepository.Version>? {
        servicesRepository.get(id, permissions) ?: return null
        return servicesRepository.listConfigurationVersions(id)
    }

    fun update(
        id: ServiceId,
        name: String,
        permissions: ResourcePermissions,
    ): ServiceEntity? = servicesRepository.update(id, name, permissions)

    @Transactional
    fun update(
        id: ServiceId,
        name: String,
        configuration: Map<String, Any>,
        links: List<ServiceLink>?,
        permissions: ResourcePermissions,
    ): ServiceEntity? {
        val existing = servicesRepository.get(id, permissions) ?: return null
        val manager = requireManager(existing.type)
        throwOnValidationErrors(manager.validateOnUpdate(existing, name, configuration))

        // Validate links before applying any change, so an invalid link leaves the service untouched.
        val distinctLinks = links?.distinctBy { it.target }
        if (distinctLinks != null) {
            validateLinks(id, existing.type, distinctLinks, permissions)
        }

        val updated = servicesRepository.update(id, name, configuration, permissions) ?: return null
        if (distinctLinks == null) {
            return updated
        }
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
        consumerType: String,
        links: List<ServiceLink>,
        permissions: ResourcePermissions,
    ) {
        val distinct = links.distinctBy { it.target }
        validateLinks(source, consumerType, distinct, permissions)
        servicesRepository.setLinks(source, distinct)
    }

    // Expects [links] already de-duplicated by target (callers pass the same list to setLinks).
    private fun validateLinks(
        source: ServiceId,
        consumerType: String,
        links: List<ServiceLink>,
        permissions: ResourcePermissions,
    ) {
        val errors = mutableListOf<ErrorMessage>()

        if (links.any { it.target == source }) {
            errors.add(ErrorMessage("SELF_LINK", "links", "a service cannot link to itself"))
        }
        links.filter { it.target != source }.forEach { link ->
            val producer = servicesRepository.get(link.target, permissions)
            if (producer == null) {
                errors.add(ErrorMessage("UNKNOWN_LINK", "links", "linked service '${link.target.uuid}' does not exist"))
            } else if (canReach(link.target, source)) {
                errors.add(
                    ErrorMessage(
                        "CIRCULAR_LINK",
                        "links",
                        "linking to service '${link.target.uuid}' would create a circular dependency",
                    ),
                )
            } else {
                errors += validateLinkVariables(consumerType, link, producer)
            }
        }
        errors += validateNoDuplicateEffectiveNames(links)

        throwOnValidationErrors(errors)
    }

    private fun validateLinkVariables(
        consumerType: String,
        link: ServiceLink,
        producer: ServiceEntity,
    ): List<ErrorMessage> {
        val exposed = requireManager(producer.type).linkVariables(consumerType).map { it.name }.toSet()
        return link.variables.flatMap { variable ->
            buildList {
                if (variable.name !in exposed) {
                    add(
                        ErrorMessage(
                            "UNKNOWN_LINK_VARIABLE",
                            "links",
                            "service '${producer.name.name}' does not expose a link variable '${variable.name}'",
                        ),
                    )
                }
                val alias = variable.alias
                if (alias != null && !VARIABLE_NAME.matches(alias)) {
                    add(ErrorMessage("INVALID_LINK_VARIABLE_ALIAS", "links", "'$alias' is not a valid variable name"))
                }
            }
        }
    }

    private fun validateNoDuplicateEffectiveNames(links: List<ServiceLink>): List<ErrorMessage> =
        links
            .flatMap { it.variables }
            .groupingBy { it.effectiveName }
            .eachCount()
            .filterValues { it > 1 }
            .keys
            .map { ErrorMessage("DUPLICATE_LINK_VARIABLE", "links", "link variable '$it' is imported more than once") }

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

    companion object {
        private val VARIABLE_NAME = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
    }
}
