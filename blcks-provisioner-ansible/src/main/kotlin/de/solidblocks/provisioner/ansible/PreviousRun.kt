package de.solidblocks.provisioner.ansible

/**
 * What became of the deployment's previous provisioning run, as the recorded ansible events tell.
 * Resolved by whoever builds the provisioner, because this module cannot read the events. It is
 * what lets the roles diff at all: ansible has no plan mode, so the diff is about whether the last
 * application went through rather than about the machine's state.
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
