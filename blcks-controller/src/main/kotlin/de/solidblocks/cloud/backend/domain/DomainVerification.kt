package de.solidblocks.cloud.backend.domain

import de.solidblocks.cloud.model.domains.DomainEntity

object DomainVerification {
    const val RECORD_LABEL = "_blcks-verification"

    const val VALUE_PREFIX = "blcks-verification="

    fun recordName(domain: DomainEntity) = "$RECORD_LABEL.${domain.name.name}"

    fun recordValue(domain: DomainEntity) = "$VALUE_PREFIX${domain.verificationToken}"
}
