package de.solidblocks.cloud.backend.jobs

import org.springframework.test.context.TestPropertySource

/**
 * Keeps the Quartz scheduler from starting so no job ever executes during the test.
 * Scheduling still works and can be asserted via the [org.quartz.Scheduler] bean.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@TestPropertySource(properties = ["spring.quartz.auto-startup=false"])
annotation class DisableJobs
