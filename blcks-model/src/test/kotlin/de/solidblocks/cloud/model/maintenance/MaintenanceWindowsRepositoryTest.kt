package de.solidblocks.cloud.model.maintenance

import de.solidblocks.base.schedule.MaintenanceWindow
import de.solidblocks.base.schedule.Recurrence
import de.solidblocks.base.schedule.TimeWindow
import de.solidblocks.base.schedule.WeekOfMonth
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.MAINTENANCE_WINDOWS
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.maintenance.MaintenanceWindowsRepository.Companion.toWeekdayMask
import de.solidblocks.cloud.model.maintenance.MaintenanceWindowsRepository.Companion.weekdaysFromMask
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataAccessException
import java.time.DayOfWeek
import java.time.LocalTime

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class MaintenanceWindowsRepositoryTest
    @Autowired
    constructor(
        private val repository: MaintenanceWindowsRepository,
        private val dsl: DSLContext,
    ) {
        private val night = TimeWindow(LocalTime.of(22, 0), LocalTime.of(2, 0))

        @Test
        fun `every recurrence is read back as it was written`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment.id

            listOf(
                MaintenanceWindow(Recurrence.Daily, night),
                MaintenanceWindow(Recurrence.Weekly(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)), night),
                MaintenanceWindow(Recurrence.Monthly(WeekOfMonth.LAST, DayOfWeek.SUNDAY), night),
            ).forEach { window ->
                repository.set(environment, window, adminPermissions()) shouldBe MaintenanceWindowWriteResult.Written
                repository.get(environment, adminPermissions()) shouldBe window
            }

            // the three writes replaced one another
            dsl.fetchCount(MAINTENANCE_WINDOWS, MAINTENANCE_WINDOWS.ENVIRONMENT.eq(environment.uuid)) shouldBe 1
        }

        @Test
        fun `a removed window is gone and removing it again is not an error`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment.id
            repository.set(environment, MaintenanceWindow(Recurrence.Daily, night), adminPermissions())

            repository.remove(environment, adminPermissions()) shouldBe MaintenanceWindowWriteResult.Written
            repository.get(environment, adminPermissions()).shouldBeNull()
            repository.remove(environment, adminPermissions()) shouldBe MaintenanceWindowWriteResult.Written
        }

        @Test
        fun `the window of an environment another tenant owns is not found`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment.id
            val other = ResourcePermissions.tenantPermissions(modelTestbed.tenantFixture().tenant.name)
            repository.set(environment, MaintenanceWindow(Recurrence.Daily, night), adminPermissions())

            repository.get(environment, other).shouldBeNull()
            repository.set(environment, MaintenanceWindow(Recurrence.Daily, night), other) shouldBe
                MaintenanceWindowWriteResult.NotFound
            repository.remove(environment, other) shouldBe MaintenanceWindowWriteResult.NotFound
        }

        @Test
        fun `an environment with a deletion request keeps its window`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment.id
            modelTestbed.environmentsRepository.requestDeletion(environment, adminPermissions())

            repository.set(environment, MaintenanceWindow(Recurrence.Daily, night), adminPermissions()) shouldBe
                MaintenanceWindowWriteResult.NotActive
            repository.remove(environment, adminPermissions()) shouldBe MaintenanceWindowWriteResult.NotActive
        }

        @Test
        fun `the windows of many environments are read at once`(modelTestbed: ModelTestbed) {
            val first = modelTestbed.tenantFixture().environment.id
            val second = modelTestbed.tenantFixture().environment.id
            val window = MaintenanceWindow(Recurrence.Daily, night)
            repository.set(first, window, adminPermissions())

            repository.getForEnvironments(listOf(first, second)) shouldBe mapOf(first to window)
        }

        /** The table refuses what the domain refuses, for a row that does not come through the repository. */
        @Test
        fun `the checks refuse a row that does not match its recurrence`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment.id

            fun insert(
                recurrence: String,
                weekdays: Short? = null,
                start: LocalTime = LocalTime.of(22, 0),
                end: LocalTime = LocalTime.of(2, 0),
            ) = dsl
                .insertInto(MAINTENANCE_WINDOWS)
                .set(MAINTENANCE_WINDOWS.ID, newId())
                .set(MAINTENANCE_WINDOWS.ENVIRONMENT, environment.uuid)
                .set(MAINTENANCE_WINDOWS.RECURRENCE, recurrence)
                .set(MAINTENANCE_WINDOWS.WEEKDAYS, weekdays)
                .set(MAINTENANCE_WINDOWS.START_TIME, start)
                .set(MAINTENANCE_WINDOWS.END_TIME, end)
                .set(MAINTENANCE_WINDOWS.CREATED, modelNow())
                .execute()

            shouldThrow<DataAccessException> { insert("weekly") }
            shouldThrow<DataAccessException> { insert("weekly", weekdays = 128) }
            shouldThrow<DataAccessException> { insert("daily", weekdays = 1) }
            shouldThrow<DataAccessException> { insert("monthly") }
            shouldThrow<DataAccessException> { insert("hourly") }
            shouldThrow<DataAccessException> { insert("daily", start = LocalTime.of(2, 0), end = LocalTime.of(2, 0)) }
            shouldThrow<DataAccessException> { insert("daily", start = LocalTime.of(2, 0, 30)) }
        }

        @Test
        fun `every set of weekdays survives the bitmask`() {
            (1 until 128).forEach { mask ->
                val days = weekdaysFromMask(mask.toShort())
                days.toWeekdayMask() shouldBe mask.toShort()
            }
            setOf(DayOfWeek.MONDAY).toWeekdayMask() shouldBe 1.toShort()
            setOf(DayOfWeek.SUNDAY).toWeekdayMask() shouldBe 64.toShort()
        }
    }
