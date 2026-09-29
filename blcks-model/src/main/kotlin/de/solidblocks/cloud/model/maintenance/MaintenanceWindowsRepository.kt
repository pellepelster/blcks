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

/**
 * The maintenance window of each environment, at most one per environment (see the
 * `maintenance-windows` changeset). Who may read or change it follows from the environment: a
 * caller that cannot see the environment cannot see its window.
 */
@Repository
class MaintenanceWindowsRepository(
    private val dsl: DSLContext,
    private val environmentsRepository: EnvironmentsRepository,
) {
    /** The window of [environment], or null when it has none or [permissions] cannot see it. */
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

    /** The windows of [environments] that have one, for a job that looks at many at once. */
    fun getForEnvironments(environments: Collection<EnvironmentId>): Map<EnvironmentId, MaintenanceWindow> =
        dsl
            .selectFrom(MAINTENANCE_WINDOWS)
            .where(MAINTENANCE_WINDOWS.ENVIRONMENT.`in`(environments.map { it.uuid }))
            .fetch()
            .associate { EnvironmentId(it.environment!!) to it.toMaintenanceWindow() }

    /**
     * Sets the window of [environment], replacing the one it had.
     *
     * The environment row is taken `FOR NO KEY UPDATE` first, so the write cannot overtake a
     * deletion request that is recorded at the same time (see [EnvironmentsRepository.create] for
     * why not `FOR UPDATE`).
     */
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

    /** Removes the window of [environment]. Removing a window that is not there is not an error. */
    @Transactional
    fun remove(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): MaintenanceWindowWriteResult {
        lockActive(environment, permissions)?.let { return it }

        dsl.deleteFrom(MAINTENANCE_WINDOWS).where(MAINTENANCE_WINDOWS.ENVIRONMENT.eq(environment.uuid)).execute()
        return MaintenanceWindowWriteResult.Written
    }

    /** Locks the environment row until commit; a refusal when it cannot be written to. */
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

        /** The `weekdays` column: bit 0 is Monday, bit 6 is Sunday. */
        fun Set<DayOfWeek>.toWeekdayMask(): Short = fold(0) { mask, day -> mask or (1 shl (day.value - 1)) }.toShort()

        fun weekdaysFromMask(mask: Short): Set<DayOfWeek> =
            DayOfWeek.entries.filterTo(sortedSetOf()) { mask.toInt() and (1 shl (it.value - 1)) != 0 }
    }
}
