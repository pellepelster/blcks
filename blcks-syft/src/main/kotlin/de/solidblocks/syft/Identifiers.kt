package de.solidblocks.syft

import kotlinx.serialization.Serializable

@JvmInline
@Serializable
value class Purl(
    val value: String,
) {
    init {
        require(value.startsWith(PREFIX)) { "not a package URL, it must start with '$PREFIX': $value" }
    }

    val type: String
        get() =
            value
                .removePrefix(PREFIX)
                .substringBefore('/')
                .substringBefore('@')
                .substringBefore('?')

    override fun toString() = value

    companion object {
        private const val PREFIX = "pkg:"

        fun parseOrNull(value: String) = if (value.startsWith(PREFIX)) Purl(value) else null
    }
}

@JvmInline
@Serializable
value class Cpe(
    val value: String,
) {
    init {
        require(value.startsWith(PREFIX)) { "not a CPE name, it must start with '$PREFIX': $value" }
    }

    val isFormattedString: Boolean
        get() = value.startsWith("cpe:2.3:")

    override fun toString() = value

    companion object {
        private const val PREFIX = "cpe:"

        fun parseOrNull(value: String) = if (value.startsWith(PREFIX)) Cpe(value) else null
    }
}
