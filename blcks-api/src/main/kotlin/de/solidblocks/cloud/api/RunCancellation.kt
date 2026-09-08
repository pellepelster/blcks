package de.solidblocks.cloud.api

/**
 * Whether the run this provisioner works for was called off, as a run attribute (see
 * [ProvisionerRunContext]). The owner of the run supplies it; a provisioner that can wait for
 * minutes reads it and gives up rather than finishing work nobody is waiting for.
 *
 * A signal rather than a flag, because the answer belongs to the caller: a job hands over its own
 * interrupt, and a run with no owner to ask carries no attribute at all.
 */
fun interface RunCancellation {
    fun isCancelled(): Boolean
}
