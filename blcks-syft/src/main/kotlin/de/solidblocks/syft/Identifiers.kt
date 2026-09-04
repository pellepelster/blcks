package de.solidblocks.syft

import kotlinx.serialization.Serializable

/**
 * A package URL as defined by the purl specification, for example
 * `pkg:deb/ubuntu/accountsservice@23.13.9-2ubuntu6.1?arch=amd64`.
 *
 * The value keeps the string that the document holds. The class only makes sure that the string has
 * the `pkg:` scheme, because a purl is the key that a vulnerability scanner matches on, and a value
 * without the scheme is not a purl.
 */
@JvmInline
@Serializable
value class Purl(
    val value: String,
) {
    init {
        require(value.startsWith(PREFIX)) { "not a package URL, it must start with '$PREFIX': $value" }
    }

    /** The purl type, for example `deb`, `npm` or `maven`. */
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

        /** Returns the purl, or `null` if [value] is not a purl. */
        fun parseOrNull(value: String) = if (value.startsWith(PREFIX)) Purl(value) else null
    }
}

/**
 * A Common Platform Enumeration name, in the 2.3 formatted string binding
 * (`cpe:2.3:a:vendor:product:version:...`) or in the 2.2 URI binding (`cpe:/a:vendor:product`).
 *
 * SPDX writes a CPE in an external reference of the `SECURITY` category, CycloneDX writes it in the
 * `cpe` field of a component.
 */
@JvmInline
@Serializable
value class Cpe(
    val value: String,
) {
    init {
        require(value.startsWith(PREFIX)) { "not a CPE name, it must start with '$PREFIX': $value" }
    }

    /** True for the 2.3 formatted string binding, false for the older URI binding. */
    val isFormattedString: Boolean
        get() = value.startsWith("cpe:2.3:")

    override fun toString() = value

    companion object {
        private const val PREFIX = "cpe:"

        /** Returns the CPE name, or `null` if [value] is not a CPE name. */
        fun parseOrNull(value: String) = if (value.startsWith(PREFIX)) Cpe(value) else null
    }
}
