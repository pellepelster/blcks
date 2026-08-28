package de.solidblocks.cloud.backend.service.model

import de.solidblocks.base.entities.ServiceId

/**
 * One group of variables a link to a service can export. The tenant ticks whole groups in the
 * link dialog, so a group is the unit of selection: what belongs together - a host and its port,
 * a user and its password - is offered together and lands together.
 *
 * [id] is what a link stores, so it has to stay stable for what it names: `connection` and `admin`
 * are fixed, a per-database group is keyed by the database's name. [segment] is the piece of the
 * variable name between the service and the variable, null for a group whose variables sit
 * directly under the service name - see `ModelConstants.linkVariableName`.
 */
data class ServiceLinkVariableGroup(
    val id: String,
    val title: String,
    val description: String?,
    val segment: String?,
    val variables: List<ServiceLinkVariable>,
)

/** One variable of a group, by its bare name - the service and group segments are put in front of it. */
data class ServiceLinkVariable(
    val name: String,
    val description: String,
    val secret: Boolean = false,
)

/** One link as the linking service's configuration document holds it: the target and the groups ticked. */
data class ServiceLinkConfiguration(
    val target: ServiceId,
    val groups: Set<String>,
)
