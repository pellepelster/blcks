package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.backend.model.toResponse
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity

/**
 * Where a service stands in one environment it was deployed into: the machine the
 * service/environment pair is placed on, or none while it waits for one.
 *
 * A deployment lands on the machine the pair has, so the console asks for a server type only where
 * there is none - an environment the service never ran in has no entry here at all, and one whose
 * machine an undeploy destroyed has an entry with no server.
 *
 * A machine that is on its way out is neither: it is still named here, and a deployment onto it is
 * refused until it is gone, so [serverDeleting] is what the console offers a wait on rather than a
 * deployment.
 */
data class ServicePlacementResponse(
    val environment: NamedResourceReferenceResponse,
    /** The machine the pair runs on; null while its slot waits for the machine a deployment brings. */
    val server: NamedResourceReferenceResponse?,
    /**
     * Whether the destroy of [server] was asked for. A deployment into this environment is refused
     * with `SERVER_DELETING` while it is true, and takes a server type again once the machine is
     * gone and [server] reads null.
     */
    val serverDeleting: Boolean,
)

fun ServiceEnvironmentEntity.toPlacementResponse() =
    ServicePlacementResponse(
        environment = environment.toResponse(),
        server = server?.toResponse(),
        serverDeleting = serverDeleting,
    )
