package de.solidblocks.provisioner.hetzner.utils

import java.security.MessageDigest

private fun String.sha256Hash() =
    MessageDigest
        .getInstance("SHA-256")
        .digest(this.toByteArray())
        .joinToString("") { "%02x".format(it) }

/**
 * Label map wrapper working around Hetzner's 63 character label value limit: overlong
 * values are stored chunked under indexed keys and reassembled on read, and values that
 * would still not fit (user data, ssh keys) are stored as hashes for change detection.
 */
class HetznerLabels(
    hetznerLabels: Map<String, String> = HashMap(),
) {
    data class HashComparisonResult(
        val matches: Boolean,
        val expectedValue: String,
        val actualValue: String?,
    )

    private val labels: HashMap<String, String> = HashMap()

    private val delimiter = "_"

    private val maxValueLength = 62

    private val maxTotalValueLength = maxValueLength * 2

    init {
        this.labels.putAll(hetznerLabels)
    }

    fun labels(): Map<String, String> = safeLabels()

    fun rawLabels(): Map<String, String> = this.labels

    fun addLabel(
        key: String,
        value: String,
    ) {
        safeStore(key, value)
    }

    fun addHashedLabel(
        key: String,
        value: String,
    ) {
        safeStore(key, value.sha256Hash())
    }

    fun hashLabelMatches(
        key: String,
        value: String,
    ): HashComparisonResult {
        val actualValue = this.safeLabels()[key]
        val expectedValue = value.sha256Hash()

        return HashComparisonResult(actualValue == expectedValue, expectedValue, actualValue)
    }

    private fun safeLabels(): Map<String, String> {
        data class IndexedLabelKey(
            val key: String,
            val index: Int,
        )

        val labelsSortedByKeyAndIndex =
            labels.entries
                .map { it.key.split(delimiter) to it.value }
                .map {
                    (IndexedLabelKey(it.first[0], it.first.getOrElse(1) { "0" }.toInt())) to it.second
                }.sortedWith(compareBy({ it.first.key }, { it.first.index }))

        val map = HashMap<String, String>()

        labelsSortedByKeyAndIndex.forEach {
            if (map[it.first.key] == null) {
                map[it.first.key] = it.second
            } else {
                map[it.first.key] = "${map[it.first.key]}${it.second}"
            }
        }

        return map
    }

    private fun safeStore(
        key: String,
        value: String,
    ) {
        if (key.contains(delimiter)) {
            throw RuntimeException("keys containing '$delimiter' are not supported")
        }

        if (value.length > maxTotalValueLength) {
            throw RuntimeException("labels values longer than $maxTotalValueLength are not supported")
        }

        if (value.length >= maxValueLength) {
            value.chunked(maxValueLength).forEachIndexed { index, s ->
                this.labels["${key}${delimiter}$index"] = s
            }
        } else {
            this.labels[key] = value
        }
    }
}
