package de.solidblocks.cloud.controller.testsupport

import org.jooq.ExecuteContext
import org.jooq.ExecuteListener
import org.jooq.ExecuteListenerProvider
import org.springframework.stereotype.Component

/**
 * Counts the statements the calling thread runs, for a test that pins the reads of a listing to a
 * number that does not grow with what it lists. A jOOQ listener bean, which Boot hands to the DSL
 * context of every backend test context. Per thread, so the jobs the scheduler runs beside a test
 * are not counted.
 */
@Component
class QueryCounter : ExecuteListenerProvider {
    private val count = ThreadLocal.withInitial { 0 }

    /** Runs [block] and answers its result with the number of statements it ran on this thread. */
    fun <T> counting(block: () -> T): Pair<T, Int> {
        val before = count.get()
        val result = block()
        return result to count.get() - before
    }

    override fun provide(): ExecuteListener =
        object : ExecuteListener {
            override fun executeStart(ctx: ExecuteContext) {
                count.set(count.get() + 1)
            }
        }
}
