package de.solidblocks.cloud.model.domains

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

/**
 * Where the verification record of a domain stands, as `DomainDiffJob` last found it. Whether a
 * verified domain still publishes its record is the domain's health, not its status.
 *
 * Entry names are stored verbatim and go over the API as they are, so they stay lowercase.
 */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class DomainStatus(
    override val tone: StatusTone,
) : EntityStatusValue {
    /** No lookup has answered yet. */
    unknown(StatusTone.unknown),

    /**
     * The domain is verified, so there is nothing to do - the word every entity uses for this quiet
     * state. Tone `ok`. Stored as `ok` before; the changeset `status-ok-to-idle` renamed the rows.
     */
    idle(StatusTone.ok),

    /** Verification was refused, for example because another tenant holds the name verified. */
    error(StatusTone.error),

    /** The verification TXT record is not there. */
    missing(StatusTone.error),

    /** A TXT record is there, but its value is not the expected one. */
    mismatch(StatusTone.error),
}
