package de.solidblocks.cloud.backend.model

import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

object Paging {
    const val DEFAULT_PAGE = 0

    const val DEFAULT_PAGE_SIZE = 25

    const val MAX_PAGE_SIZE = 200

    fun page(page: Int?): Int =
        (page ?: DEFAULT_PAGE).also {
            if (it < 0) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "page out of range")
            }
        }

    fun pageSize(
        pageSize: Int?,
        max: Int = MAX_PAGE_SIZE,
        default: Int = DEFAULT_PAGE_SIZE,
    ): Int =
        (pageSize ?: default.coerceAtMost(max)).also {
            if (it !in 1..max) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "page size out of range")
            }
        }
}
