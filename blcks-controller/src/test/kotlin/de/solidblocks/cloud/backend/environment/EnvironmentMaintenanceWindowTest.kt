package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.backend.environment.model.MaintenanceRecurrence
import de.solidblocks.cloud.backend.environment.model.MaintenanceWindowRequest
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.time.DayOfWeek
import java.time.Instant
import java.util.UUID

/** The maintenance window tab of an environment: read, set, remove, and what is refused. */
@BackendServiceTest
class EnvironmentMaintenanceWindowTest
    @Autowired
    constructor(
        private val controller: EnvironmentMaintenanceWindowController,
        private val service: EnvironmentMaintenanceWindowService,
    ) {
        private val saturdayNight =
            MaintenanceWindowRequest(MaintenanceRecurrence.weekly, days = listOf(DayOfWeek.SATURDAY), start = "22:00", end = "02:00")

        @Test
        fun `an environment starts without a window and answers the limits`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()

            val response = controller.get(tenantPrincipal(fixture.tenant), fixture.environment.id.uuid)

            response.window.shouldBeNull()
            response.next.shouldBeNull()
            response.limits.minMinutes shouldBe 120
            response.limits.maxMinutes shouldBe 240
            response.limits.stepMinutes shouldBe 15
        }

        /** 2026-09-29 is a Tuesday, so the next Saturday window opens on 2026-10-03. */
        @Test
        fun `a set window is read back with its next opening`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val now = Instant.parse("2026-09-29T12:00:00Z")

            val response = service.set(fixture.environment.id, saturdayNight, adminPermissions(), now).shouldNotBeNull()

            response.window shouldBe
                controller.get(tenantPrincipal(fixture.tenant), fixture.environment.id.uuid).window
            response.window!!.days shouldBe listOf(DayOfWeek.SATURDAY)
            response.window.start shouldBe "22:00"
            response.next!!.start shouldBe Instant.parse("2026-10-03T22:00:00Z")
            response.next.end shouldBe Instant.parse("2026-10-04T02:00:00Z")
        }

        @Test
        fun `a monthly window replaces a weekly one, and remove clears it`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val principal = tenantPrincipal(fixture.tenant)
            val id = fixture.environment.id.uuid
            controller.set(principal, id, saturdayNight)

            val monthly =
                controller.set(
                    principal,
                    id,
                    MaintenanceWindowRequest(
                        MaintenanceRecurrence.monthly,
                        days = listOf(DayOfWeek.MONDAY),
                        week = de.solidblocks.base.schedule.WeekOfMonth.LAST,
                        day = DayOfWeek.SUNDAY,
                        start = "01:00",
                        end = "03:00",
                    ),
                )
            // days belong to a weekly window only and are not kept for a monthly one
            monthly.window!!.days.shouldBeNull()
            monthly.window.week shouldBe de.solidblocks.base.schedule.WeekOfMonth.LAST

            controller.delete(principal, id)
            controller.get(principal, id).window.shouldBeNull()
        }

        @Test
        fun `a malformed window is refused with an error per field`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val principal = tenantPrincipal(fixture.tenant)
            val id = fixture.environment.id.uuid

            shouldThrow<ValidationErrorsException> {
                controller.set(
                    principal,
                    id,
                    MaintenanceWindowRequest(MaintenanceRecurrence.weekly, start = "2:00", end = "24:00"),
                )
            }.errors.map { it.field } shouldContainExactlyInAnyOrder listOf("start", "end", "days")

            shouldThrow<ValidationErrorsException> {
                controller.set(
                    principal,
                    id,
                    MaintenanceWindowRequest(MaintenanceRecurrence.monthly, start = "02:00", end = "04:00"),
                )
            }.errors.map { it.field } shouldContainExactlyInAnyOrder listOf("week", "day")

            shouldThrow<ValidationErrorsException> {
                controller.set(
                    principal,
                    id,
                    MaintenanceWindowRequest(MaintenanceRecurrence.daily, start = "02:00", end = "02:00"),
                )
            }.errors.single().field shouldBe "end"

            controller.get(principal, id).window.shouldBeNull()
        }

        @Test
        fun `a window outside the limits is refused`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val principal = tenantPrincipal(fixture.tenant)
            val id = fixture.environment.id.uuid

            shouldThrow<ValidationErrorsException> {
                controller.set(
                    principal,
                    id,
                    MaintenanceWindowRequest(MaintenanceRecurrence.daily, start = "22:00", end = "02:15"),
                )
            }.errors.single().code shouldBe ErrorCodes.MAX

            shouldThrow<ValidationErrorsException> {
                controller.set(
                    principal,
                    id,
                    MaintenanceWindowRequest(MaintenanceRecurrence.daily, start = "02:00", end = "03:45"),
                )
            }.errors.single().code shouldBe ErrorCodes.MIN

            shouldThrow<ValidationErrorsException> {
                controller.set(
                    principal,
                    id,
                    MaintenanceWindowRequest(MaintenanceRecurrence.daily, start = "02:10", end = "04:30"),
                )
            }.errors.single().field shouldBe "start"
        }

        @Test
        fun `another tenant's environment is not found`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val stranger = tenantPrincipal(modelTestbed.tenantFixture().tenant)

            listOf(
                { controller.get(stranger, fixture.environment.id.uuid) },
                { controller.set(stranger, fixture.environment.id.uuid, saturdayNight) },
                { controller.delete(stranger, fixture.environment.id.uuid) },
                { controller.get(stranger, UUID.randomUUID()) },
            ).forEach { call ->
                shouldThrow<ResponseStatusException>(call).statusCode shouldBe HttpStatus.NOT_FOUND
            }
        }

        @Test
        fun `an environment with a deletion request refuses a new window`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            modelTestbed.environmentsRepository.requestDeletion(EnvironmentId(fixture.environment.id.uuid), adminPermissions())

            shouldThrow<ValidationErrorsException> {
                controller.set(tenantPrincipal(fixture.tenant), fixture.environment.id.uuid, saturdayNight)
            }.errors.single().code shouldBe ErrorCodes.REJECTED
        }
    }
