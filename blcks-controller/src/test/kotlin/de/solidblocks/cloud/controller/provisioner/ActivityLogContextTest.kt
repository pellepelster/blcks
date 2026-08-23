package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.log.ActivityLogEntity
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
class ActivityLogContextTest
    @Autowired
    constructor(
        private val activityLogService: ActivityLogService,
    ) {
        /**
         * Oldest first, by id: the log reads newest first, and a flush writes its lines within the
         * same timestamp - the ids are time ordered (uuid v7), so they are what puts a flushed
         * batch back in the order it was logged.
         */
        private fun entries(tenant: TenantEntity): List<ActivityLogEntity> =
            activityLogService
                .logs(adminPermissions(), tenant.id)
                .entries
                .filter { it.line.startsWith("test:") }
                .sortedBy { it.id.uuid.toString() }

        private fun lines(tenant: TenantEntity) = entries(tenant).map { it.line }

        @Test
        fun `lines are recorded against the entity`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val log = ActivityLogContext(activityLogService, tenant)
            log.info("test: planning changes")
            log.error("test: it broke")

            entries(tenant).map { it.line to it.severity } shouldContainExactly
                listOf(
                    "test: planning changes" to ActivityLogSeverity.info,
                    "test: it broke" to ActivityLogSeverity.error,
                )
        }

        @Test
        fun `an indented line hangs under the last line of its parent`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val log = ActivityLogContext(activityLogService, tenant)
            log.info("test: planning changes")
            val nested = log.indent()
            nested.info("test: will create server")
            nested.indent().info("test: - image changed")

            val recorded = entries(tenant).associateBy { it.line }
            val root = recorded.getValue("test: planning changes")
            val child = recorded.getValue("test: will create server")
            val grandchild = recorded.getValue("test: - image changed")

            root.parent.shouldBeNull()
            child.parent shouldBe root.id
            grandchild.parent shouldBe child.id
        }

        @Test
        fun `a line logged after the parent moved on hangs under the parent's newest line`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val log = ActivityLogContext(activityLogService, tenant)
            log.info("test: planning changes")
            log.indent().info("test: will create server")
            log.info("test: rolling out changes")
            log.indent().info("test: applying server")

            val recorded = entries(tenant).associateBy { it.line }
            recorded.getValue("test: will create server").parent shouldBe recorded.getValue("test: planning changes").id
            recorded.getValue("test: applying server").parent shouldBe recorded.getValue("test: rolling out changes").id
        }

        @Test
        fun `debug is not recorded`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            ActivityLogContext(activityLogService, tenant).debug("test: diff status is up_to_date")

            lines(tenant).shouldBeEmpty()
        }

        @Test
        fun `a buffered context records nothing until it is flushed`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val log = ActivityLogContext(activityLogService, tenant, buffered = true)
            log.info("test: planning changes")
            log.indent().info("test: will create server")
            lines(tenant).shouldBeEmpty()

            log.flush()

            lines(tenant) shouldContainExactly listOf("test: planning changes", "test: will create server")
        }

        @Test
        fun `a flushed buffer keeps the nesting the lines were logged with`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val log = ActivityLogContext(activityLogService, tenant, buffered = true)
            log.info("test: planning changes")
            log.indent().info("test: will create server")
            log.flush()

            val recorded = entries(tenant).associateBy { it.line }
            recorded.getValue("test: will create server").parent shouldBe recorded.getValue("test: planning changes").id
        }

        @Test
        fun `a discarded buffer records nothing`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val log = ActivityLogContext(activityLogService, tenant, buffered = true)
            log.info("test: planning changes")
            log.discard()
            log.flush()

            lines(tenant).shouldBeEmpty()
        }

        @Test
        fun `an error flushes what the buffer held`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val log = ActivityLogContext(activityLogService, tenant, buffered = true)
            log.info("test: planning changes")
            log.error("test: it broke")

            lines(tenant) shouldContainExactly listOf("test: planning changes", "test: it broke")
        }

        @Test
        fun `lines logged after a flush are recorded as they come`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val log = ActivityLogContext(activityLogService, tenant, buffered = true)
            log.flush()
            log.info("test: applying server")

            lines(tenant) shouldContainExactly listOf("test: applying server")
            entries(tenant).single().parent.shouldBeNull()
        }

        @Test
        fun `a warning flushes what the buffer held`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val log = ActivityLogContext(activityLogService, tenant, buffered = true)
            log.info("test: planning changes")
            log.warning("test: could not determine status")

            entries(tenant).map { it.line to it.severity } shouldContainExactly
                listOf(
                    "test: planning changes" to ActivityLogSeverity.info,
                    "test: could not determine status" to ActivityLogSeverity.warning,
                )
        }
    }
