package de.solidblocks.cloud.model.domains

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

/**
 * [missing] and [mismatch] describe the dns records a domain needs. Nothing writes them yet:
 * `DomainDiffJob` reports [ok] unconditionally, and the dns lookup feeds the domain's health.
 *
 * Entry names are stored verbatim and go over the API as they are, so they stay lowercase.
 */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class DomainStatus(
    override val tone: StatusTone,
) : EntityStatusValue {
    unknown(StatusTone.unknown),
    ok(StatusTone.ok),
    error(StatusTone.error),
    missing(StatusTone.error),
    mismatch(StatusTone.error),
}
