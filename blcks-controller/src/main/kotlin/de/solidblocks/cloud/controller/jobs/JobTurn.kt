package de.solidblocks.cloud.controller.jobs

/**
 * Whether a fire of a [BaseEntityJob] runs or lets something else go first; what
 * [BaseEntityJob.turn] answers. A wait, not an end: the job stays scheduled either way, and
 * [BaseEntityJob.isRetired] is what removes it.
 */
sealed interface JobTurn {
    /** Nothing is in the way, the job runs this fire. */
    data object Run : JobTurn

    /** This fire is let go. [reason] names what is being waited for and is logged. */
    data class StandAside(
        val reason: String,
    ) : JobTurn
}
