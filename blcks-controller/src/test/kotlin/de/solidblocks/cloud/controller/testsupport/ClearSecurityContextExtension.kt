package de.solidblocks.cloud.controller.testsupport

import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.springframework.security.core.context.SecurityContextHolder

class ClearSecurityContextExtension : AfterEachCallback {
    override fun afterEach(context: ExtensionContext) = SecurityContextHolder.clearContext()
}
