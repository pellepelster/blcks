package de.solidblocks.cloud.model

/**
 * One window into a list, and how many entries the whole list holds. The model-side counterpart of
 * the wire shape a controller answers, so a repository or a service hands a page around without
 * knowing what the response looks like.
 *
 * [page] is 0-based. [total] counts every entry that matched, not the entries in [items]. A page
 * past the end is an empty [items] with the same [total]: asking for it is not an error, because
 * a list can shrink between two reads of it.
 */
data class Page<T>(
    val items: List<T>,
    val total: Long,
    val page: Int,
    val pageSize: Int,
) {
    /** Maps the entries and keeps the window, for a caller that pages entities and answers models. */
    fun <R> map(entry: (T) -> R) = Page(items.map(entry), total, page, pageSize)

    /**
     * Maps the entries together and keeps the window, for a caller that resolves what every entry
     * needs in one read rather than once per entry. [entries] answers one result per entry, in order.
     */
    fun <R> mapAll(entries: (List<T>) -> List<R>) = Page(entries(items), total, page, pageSize)

    companion object {
        /**
         * Cuts [page] out of a list already in memory, for a list that cannot be paged in the
         * query: a document parsed out of a blob, or an answer from a service that counts before
         * it can offset. Prefer an offset query wherever the store can do one.
         */
        fun <T> of(
            all: List<T>,
            page: Int,
            pageSize: Int,
        ) = Page(
            items = all.drop(page * pageSize).take(pageSize),
            total = all.size.toLong(),
            page = page,
            pageSize = pageSize,
        )
    }
}
