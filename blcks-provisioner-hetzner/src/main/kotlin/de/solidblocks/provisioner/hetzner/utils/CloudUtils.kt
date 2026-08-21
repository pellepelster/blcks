package de.solidblocks.provisioner.hetzner.utils

class ByteSize(
    val bytes: Long,
) {
    fun gigabytes() = (bytes / 1000 / 1000 / 1000).toInt()

    companion object {
        fun fromGigabytes(gigabytes: Int) = ByteSize(gigabytes.toLong() * 1000 * 1000 * 1000)
    }
}

infix fun <T> List<T>.equalsIgnoreOrder(other: List<T>) = this.size == other.size && this.toSet() == other.toSet()

fun <T> Iterable<T>.joinToStringOrEmpty(
    separator: CharSequence = ", ",
    empty: String = "<none>",
    transform: (T) -> CharSequence,
): String =
    if (this.count() == 0) {
        empty
    } else {
        this.joinToString(separator) { transform.invoke(it) }
    }
