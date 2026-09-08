package de.solidblocks.cloud.controller.jobs

import org.springframework.test.context.TestPropertySource

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@TestPropertySource(properties = ["spring.quartz.auto-startup=false"])
annotation class DisableJobs
