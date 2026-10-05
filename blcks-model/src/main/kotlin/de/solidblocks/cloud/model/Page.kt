package de.solidblocks.cloud.model

data class Page<T>(
    val items: List<T>,
    val total: Long,
    val page: Int,
    val pageSize: Int,
) {
    fun <R> map(entry: (T) -> R) = Page(items.map(entry), total, page, pageSize)

    fun <R> mapAll(entries: (List<T>) -> List<R>) = Page(entries(items), total, page, pageSize)

    companion object {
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
