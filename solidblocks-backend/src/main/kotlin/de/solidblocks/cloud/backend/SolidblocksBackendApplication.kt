package de.solidblocks.cloud.backend

import de.solidblocks.cloud.model.ModelConfiguration
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Import

@SpringBootApplication
@Import(ModelConfiguration::class)
class SolidblocksBackendApplication

fun main(args: Array<String>) {
    runApplication<SolidblocksBackendApplication>(*args)
}
