package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.base.entities.Entity
import de.solidblocks.cloud.backend.Constants.jobGroupName
import org.quartz.JobKey
import org.quartz.Scheduler
import org.quartz.Trigger
import org.quartz.TriggerKey

/**
 * The key a job of [entity] is scheduled under. Derived from [jobGroupName] rather than the
 * entity id, because what shares a group is a rule of its own - deployments of one service and
 * environment share theirs.
 */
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
