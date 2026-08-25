package de.solidblocks.base.entities

/**
 * The ids a tenant and an environment are known by at the log store, whose tenants are pairs of
 * unsigned 32 bit integers. Assigned from a sequence starting at 1: `0` is the root tenant the
 * platform's own writers use, and no tenant may ever be given it.
 */
open class LogsTenantId(
    val value: Long,
) {
    init {
        require(value in 1..MAX_VALUE) { "a logs tenant id must be between 1 and $MAX_VALUE, got $value" }
    }

    override fun toString() = value.toString()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as LogsTenantId
        return value == other.value
    }

    override fun hashCode(): Int = value.hashCode()

    companion object {
        const val MAX_VALUE = 4294967295L
    }
}

class LogsAccountId(
    value: Long,
) : LogsTenantId(value)

class LogsProjectId(
    value: Long,
) : LogsTenantId(value)
