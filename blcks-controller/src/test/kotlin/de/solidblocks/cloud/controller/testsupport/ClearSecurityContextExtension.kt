package de.solidblocks.cloud.controller.testsupport

import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.springframework.security.core.context.SecurityContextHolder

/**
 * Clears the security context after each test. It is held in a thread local that outlives the test
 * on a reused junit thread, so an authentication left behind silently authenticates the next one.
 */
class ClearSecurityContextExtension : AfterEachCallback {
    override fun afterEach(context: ExtensionContext) = SecurityContextHolder.clearContext()
}
