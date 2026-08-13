package de.solidblocks.cloud.model.domains

import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.StatusTone

/**
 * [missing] and [mismatch] describe the DNS records a domain needs; nothing writes them yet —
 * `DomainDiffJob` reports [ok] unconditionally and the DNS lookup currently only feeds the
 * domain's health. They are the vocabulary that motivated splitting status per entity.
 *
 * Entry names are persisted verbatim and go over the API as-is, so they keep their lowercase casing.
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
