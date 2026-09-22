package de.solidblocks.cloud.backend.domain

import de.solidblocks.cloud.model.domains.DomainEntity

/**
 * The record a tenant publishes to prove control of a domain: a TXT record on a label below the
 * name, carrying the domain's token. Only whoever writes the zone can set it, which is what makes
 * the proof; that the name points at the platform proves nothing, because the owner may have
 * pointed it here before another tenant registered it.
 *
 * A label of its own, so the record fits beside a CNAME at the name, which may carry no other
 * record, and on an apex.
 */
object DomainVerification {
    /** The label the TXT record is published under, below the domain. */
    const val RECORD_LABEL = "_blcks-verification"

    /** What the TXT string starts with, before the token. */
    const val VALUE_PREFIX = "blcks-verification="

    /** `_blcks-verification.<domain>`: where the record is looked up. */
    fun recordName(domain: DomainEntity) = "$RECORD_LABEL.${domain.name.name}"

    /** `blcks-verification=<token>`: the one string the record has to carry. */
    fun recordValue(domain: DomainEntity) = "$VALUE_PREFIX${domain.verificationToken}"
}
