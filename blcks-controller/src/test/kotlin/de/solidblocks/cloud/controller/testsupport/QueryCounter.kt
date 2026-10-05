package de.solidblocks.cloud.controller.testsupport

import org.jooq.ExecuteContext
import org.jooq.ExecuteListener
import org.jooq.ExecuteListenerProvider
import org.springframework.stereotype.Component

@Component
class QueryCounter : ExecuteListenerProvider {
    private val count = ThreadLocal.withInitial { 0 }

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
