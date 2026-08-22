package de.solidblocks.cloud.backend.deployment

/**
 * A new deployment could not take over from the one it supersedes because that deployment's
 * provisioning run refused to stop in time. Transient by nature - the run finishes or hits its
 * next interruption checkpoint - so the caller retries rather than anything being broken.
 */
class DeploymentBusyException(
    message: String,
) : RuntimeException(message)
