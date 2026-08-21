package de.solidblocks.cloud.controller.jobs

/**
 * Thrown by [BaseEntityJob.checkInterrupted] when the scheduler asked the running job to stop.
 *
 * Distinct from a failure on purpose: a job is interrupted because its entity was retired (a
 * superseded deployment, a purged tenant), so the run is abandoned without recording a status -
 * writing one would attribute an error to an entity that simply no longer owns the work.
 */
class JobInterruptedException(
    message: String,
) : RuntimeException(message)
