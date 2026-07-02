package de.solidblocks.cloud.backend

import de.solidblocks.cloud.backend.jobs.JobsContextConfiguration
import de.solidblocks.cloud.model.ModelConfiguration
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.context.annotation.Import

@SpringBootConfiguration
@EnableAutoConfiguration
@Import(ModelConfiguration::class, JobsContextConfiguration::class)
class BackendTestConfiguration
