package de.solidblocks.cloud.controller.jobs

import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.springframework.test.context.junit.jupiter.SpringExtension

class JobCleanupExtension :
    BeforeEachCallback,
    AfterAllCallback {
    override fun beforeEach(context: ExtensionContext) = cancelAndRemoveAllJobs(context)

    override fun afterAll(context: ExtensionContext) = cancelAndRemoveAllJobs(context)

    private fun cancelAndRemoveAllJobs(context: ExtensionContext) {
        SpringExtension.getApplicationContext(context).getBean(JobManager::class.java).cancelAndRemoveAllJobs()
    }
}
