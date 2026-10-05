package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.base.entities.Entity
import de.solidblocks.cloud.backend.Constants.jobGroupName
import org.quartz.JobKey
import org.quartz.Scheduler
import org.quartz.Trigger
import org.quartz.TriggerKey

fun jobKeyFor(
    jobName: String,
    entity: Entity<*>,
): JobKey = JobKey.jobKey(jobName, jobGroupName(entity))

fun Scheduler.hasJob(
    jobName: String,
    entity: Entity<*>,
): Boolean = checkExists(jobKeyFor(jobName, entity))

fun Scheduler.triggerFor(
    jobName: String,
    entity: Entity<*>,
): Trigger? = getTrigger(TriggerKey.triggerKey(jobName, jobGroupName(entity)))
