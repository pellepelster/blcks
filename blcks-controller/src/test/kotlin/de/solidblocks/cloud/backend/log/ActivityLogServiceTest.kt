package de.solidblocks.cloud.backend.log

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class ActivityLogServiceTest
    @Autowired
    constructor(
        private val activityLogService: ActivityLogService,
        private val userService: UserService,
    ) {
        @AfterEach
        fun clearSecurityContext() {
            SecurityContextHolder.clearContext()
        }

        private fun authenticate(
            subject: String,
            tenant: TenantEntity,
        ) {
            val principal =
                SolidblocksJwtPrincipal(
                    subject = subject,
                    email = "actor@blcks.local",
                    groups = listOf("/${tenant.name.name}"),
                    tenant = tenant.id,
                    tenantName = tenant.name,
                )
            SecurityContextHolder.getContext().authentication =
                UsernamePasswordAuthenticationToken(principal, null, emptyList())
        }

        @Test
        fun `log attributes the entry to the authenticated user`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val subject = UUID.randomUUID().toString()
            val user = userService.addUser(randomName("user"), subject, tenant.id)
            authenticate(subject, tenant)

            activityLogService.log(tenant, ActivityLogSeverity.info, "did a thing")

            val entry = activityLogService.logs(adminPermissions(), tenant.id).entries.first { it.line == "did a thing" }
            entry.actor shouldBe user.id
        }

        @Test
        fun `log records no actor without a security context`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            activityLogService.log(tenant, ActivityLogSeverity.info, "system action")

            val entry = activityLogService.logs(adminPermissions(), tenant.id).entries.first { it.line == "system action" }
            entry.actor.shouldBeNull()
        }

        @Test
        fun `scope nests the entries logged through it below its own entry`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val id =
                activityLogService.scope(tenant, "creating server") { scope ->
                    scope.log(ActivityLogSeverity.info, "creating disk")
                    scope.log(ActivityLogSeverity.info, "attaching disk")
                    scope.id
                }

            val entries = activityLogService.logs(adminPermissions(), tenant.id).entries

            entries.map { it.line } shouldBe listOf("creating server", "creating disk", "attaching disk")
            entries.map { it.parent } shouldBe listOf(null, id, id)
        }

        @Test
        fun `scope nests arbitrarily deep`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            activityLogService.scope(tenant, "creating server") { server ->
                server.scope("creating disk") { disk ->
                    disk.log(ActivityLogSeverity.info, "formatting disk")
                }
            }

            val entries = activityLogService.logs(adminPermissions(), tenant.id).entries
            val byLine = entries.associateBy { it.line }

            entries.map { it.line } shouldBe listOf("creating server", "creating disk", "formatting disk")
            byLine.getValue("creating disk").parent shouldBe byLine.getValue("creating server").id
            byLine.getValue("formatting disk").parent shouldBe byLine.getValue("creating disk").id
        }

        @Test
        fun `scope records an error sub entry and rethrows when the block fails`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            shouldThrow<IllegalStateException> {
                activityLogService.scope<Unit>(tenant, "creating server") {
                    throw IllegalStateException("no capacity left")
                }
            }

            val entries = activityLogService.logs(adminPermissions(), tenant.id).entries

            entries.map { it.line } shouldBe listOf("creating server", "no capacity left")
            entries.last().severity shouldBe ActivityLogSeverity.error
            entries.last().parent shouldBe entries.first().id
        }

        @Test
        fun `scope returns the value of its block`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            activityLogService.scope(tenant, "counting") { 42 } shouldBe 42
        }

        @Test
        fun `log with a message pair nests the outcome below the start line`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            activityLogService.log(tenant, "rotating key", "rotation failed", "rotation succeeded") { true } shouldBe true

            val entries = activityLogService.logs(adminPermissions(), tenant.id).entries

            entries.map { it.line } shouldBe listOf("rotating key", "rotation succeeded")
            entries.last().parent shouldBe entries.first().id
        }

        @Test
        fun `log with a message pair records the failure as a sub entry`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            activityLogService.log(tenant, "rotating key", "rotation failed", "rotation succeeded") { false } shouldBe false

            val entries = activityLogService.logs(adminPermissions(), tenant.id).entries

            entries.map { it.line } shouldBe listOf("rotating key", "rotation failed")
            entries.last().severity shouldBe ActivityLogSeverity.error
        }

        @Test
        fun `scope attributes every entry of the tree to the authenticated user`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val subject = UUID.randomUUID().toString()
            val user = userService.addUser(randomName("user"), subject, tenant.id)
            authenticate(subject, tenant)

            activityLogService.scope(tenant, "creating server") { it.log(ActivityLogSeverity.info, "creating disk") }

            activityLogService.logs(adminPermissions(), tenant.id).entries.forEach { it.actor shouldBe user.id }
        }
    }
