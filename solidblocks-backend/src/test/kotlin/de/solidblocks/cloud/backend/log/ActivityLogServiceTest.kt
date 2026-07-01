package de.solidblocks.cloud.backend.log

import de.solidblocks.cloud.backend.BackendModelTestConfiguration
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendModelTestConfiguration::class,
        ActivityLogService::class,
        UserService::class,
        TenantsService::class,
        JobManager::class,
    ],
)
class ActivityLogServiceTest
    @Autowired
    constructor(
        private val activityLogService: ActivityLogService,
        private val userService: UserService,
        private val tenantsService: TenantsService,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(ACTIVITY_LOG).execute()
            dsl.deleteFrom(USERS).execute()
            dsl.deleteFrom(TENANTS).execute()
        }

        @AfterEach
        fun clearSecurityContext() {
            SecurityContextHolder.clearContext()
        }

        private fun randomName() = "a-" + UUID.randomUUID().toString().replace("-", "")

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
        fun `log attributes the entry to the authenticated user`() {
            val tenant = tenantsService.create(randomName(), adminPermissions())
            val subject = UUID.randomUUID().toString()
            val user = userService.addUser(randomName(), subject, tenant.id)
            authenticate(subject, tenant)

            activityLogService.log(tenant, ActivityLogSeverity.info, "did a thing")

            val entry = activityLogService.logs(adminPermissions(), tenant.id).entries.first { it.line == "did a thing" }
            entry.actor shouldBe user.id
        }

        @Test
        fun `log records no actor without a security context`() {
            val tenant = tenantsService.create(randomName(), adminPermissions())

            activityLogService.log(tenant, ActivityLogSeverity.info, "system action")

            val entry = activityLogService.logs(adminPermissions(), tenant.id).entries.first { it.line == "system action" }
            entry.actor.shouldBeNull()
        }
    }
