package de.solidblocks.cloud.controller.testsupport

import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers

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
