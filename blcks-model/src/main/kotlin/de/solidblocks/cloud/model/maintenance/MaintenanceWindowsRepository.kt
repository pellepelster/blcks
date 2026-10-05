package de.solidblocks.cloud.model.maintenance

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.schedule.MaintenanceWindow
import de.solidblocks.base.schedule.Recurrence
import de.solidblocks.base.schedule.TimeWindow
import de.solidblocks.base.schedule.WeekOfMonth
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.records.MaintenanceWindowsRecord
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.MAINTENANCE_WINDOWS
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.DayOfWeek

@Repository
class MaintenanceWindowsRepository(
    private val dsl: DSLContext,
    private val environmentsRepository: EnvironmentsRepository,
) {
    fun get(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): MaintenanceWindow? {
        environmentsRepository.get(environment, permissions) ?: return null
        return dsl
            .selectFrom(MAINTENANCE_WINDOWS)
            .where(MAINTENANCE_WINDOWS.ENVIRONMENT.eq(environment.uuid))
            .fetchOne()
            ?.toMaintenanceWindow()
    }

    fun getForEnvironments(environments: Collection<EnvironmentId>): Map<EnvironmentId, MaintenanceWindow> =
        dsl
            .selectFrom(MAINTENANCE_WINDOWS)
            .where(MAINTENANCE_WINDOWS.ENVIRONMENT.`in`(environments.map { it.uuid }))
            .fetch()
            .associate { EnvironmentId(it.environment!!) to it.toMaintenanceWindow() }

    @Transactional
    fun set(
        environment: EnvironmentId,
        window: MaintenanceWindow,
        permissions: ResourcePermissions,
    ): MaintenanceWindowWriteResult {
        lockActive(environment, permissions)?.let { return it }

        val now = modelNow()
        val columns = window.columns()
        dsl
            .insertInto(MAINTENANCE_WINDOWS)
            .set(MAINTENANCE_WINDOWS.ID, newId())
            .set(MAINTENANCE_WINDOWS.ENVIRONMENT, environment.uuid)
            .set(columns)
            .set(MAINTENANCE_WINDOWS.CREATED, now)
            .onConflict(MAINTENANCE_WINDOWS.ENVIRONMENT)
            .doUpdate()
            .set(columns)
            .set(MAINTENANCE_WINDOWS.UPDATED, now)
            .execute()

        return MaintenanceWindowWriteResult.Written
    }

    @Transactional
    fun remove(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): MaintenanceWindowWriteResult {
        lockActive(environment, permissions)?.let { return it }

        dsl.deleteFrom(MAINTENANCE_WINDOWS).where(MAINTENANCE_WINDOWS.ENVIRONMENT.eq(environment.uuid)).execute()
        return MaintenanceWindowWriteResult.Written
    }

    private fun lockActive(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): MaintenanceWindowWriteResult? {
        environmentsRepository.get(environment, permissions) ?: return MaintenanceWindowWriteResult.NotFound

        val row =
            dsl
                .selectFrom(ENVIRONMENTS)
                .where(ENVIRONMENTS.ID.eq(environment.uuid))
                .forNoKeyUpdate()
                .fetchOne() ?: return MaintenanceWindowWriteResult.NotFound

        return if (row.deletionRequested != null || row.deleted != null) MaintenanceWindowWriteResult.NotActive else null
    }

    private fun MaintenanceWindow.columns(): Map<*, *> {
        val recurrence = recurrence
        return mapOf(
            MAINTENANCE_WINDOWS.RECURRENCE to recurrence.column(),
            MAINTENANCE_WINDOWS.WEEKDAYS to (recurrence as? Recurrence.Weekly)?.days?.toWeekdayMask(),
            MAINTENANCE_WINDOWS.MONTH_WEEK to (recurrence as? Recurrence.Monthly)?.week?.name?.lowercase(),
            MAINTENANCE_WINDOWS.MONTH_WEEKDAY to (recurrence as? Recurrence.Monthly)?.day?.value?.toShort(),
            MAINTENANCE_WINDOWS.START_TIME to time.start,
            MAINTENANCE_WINDOWS.END_TIME to time.end,
        )
    }

    private fun Recurrence.column() =
        when (this) {
            Recurrence.Daily -> DAILY
            is Recurrence.Weekly -> WEEKLY
            is Recurrence.Monthly -> MONTHLY
        }

    private fun MaintenanceWindowsRecord.toMaintenanceWindow() =
        MaintenanceWindow(
            recurrence =
                when (recurrence) {
                    DAILY -> Recurrence.Daily
                    WEEKLY -> Recurrence.Weekly(weekdaysFromMask(weekdays!!))
                    MONTHLY ->
                        Recurrence.Monthly(
                            WeekOfMonth.valueOf(monthWeek!!.uppercase()),
                            DayOfWeek.of(monthWeekday!!.toInt()),
                        )
                    else -> error("maintenance window $id has the unknown recurrence '$recurrence'")
                },
            time = TimeWindow(startTime!!, endTime!!),
        )

    companion object {
        const val DAILY = "daily"
        const val WEEKLY = "weekly"
        const val MONTHLY = "monthly"

        fun Set<DayOfWeek>.toWeekdayMask(): Short = fold(0) { mask, day -> mask or (1 shl (day.value - 1)) }.toShort()

        fun weekdaysFromMask(mask: Short): Set<DayOfWeek> =
            DayOfWeek.entries.filterTo(sortedSetOf()) { mask.toInt() and (1 shl (it.value - 1)) != 0 }
    }
}
