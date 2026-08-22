package de.solidblocks.provisioner.ansible

/**
 * What became of the deployment's previous provisioning run, as far as the recorded ansible events
 * tell. Resolved by whoever builds the provisioner - this module cannot read the events itself -
 * and the whole reason the roles can diff at all: ansible has no plan mode, so the diff is about
 * whether the last application went through, not about the machine's state.
 */
enum class PreviousRun {
    /** No run was ever recorded: the roles were never applied. */
    NONE,

    /** The last run reported failed or unreachable hosts - or died before reporting at all. */
    FAILED,

    /** The last run's recap was clean on every host. */
    SUCCEEDED,

    /** Nobody tracks runs here (no deployment target); the roles ride along as they always did. */
    UNKNOWN,
}
