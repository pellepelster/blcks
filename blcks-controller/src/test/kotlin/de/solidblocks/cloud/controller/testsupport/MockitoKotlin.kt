package de.solidblocks.cloud.controller.testsupport

import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers

/**
 * Mockito's matchers register the matcher and return null, which Kotlin's call-site intrinsics
 * reject for a non-null parameter. Routing them through a Kotlin-typed helper skips that check -
 * the returned null is never read, it only satisfies the signature.
 */
@Suppress("UNCHECKED_CAST")
fun <T> anyArg(): T {
    ArgumentMatchers.any<T>()
    return null as T
}

@Suppress("UNCHECKED_CAST")
fun <T> capture(captor: ArgumentCaptor<T>): T {
    captor.capture()
    return null as T
}

@Suppress("UNCHECKED_CAST")
fun <T> eqArg(value: T): T {
    ArgumentMatchers.eq(value)
    return null as T
}
