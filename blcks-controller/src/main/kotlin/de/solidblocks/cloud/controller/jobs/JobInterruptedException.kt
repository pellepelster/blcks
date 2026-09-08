package de.solidblocks.cloud.controller.jobs

/**
 * Thrown by [BaseEntityJob.checkInterrupted] when the scheduler asked the running job to stop.
 *
 * Not a failure: a job is interrupted because its entity was retired, so the run is abandoned
 * without a status. Writing one would attribute an error to an entity that no longer owns the work.
 */
class JobInterruptedException(
    message: String,
) : RuntimeException(message)
