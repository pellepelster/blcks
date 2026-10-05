package de.solidblocks.base.entities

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
