package de.solidblocks.cloud.backend

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Import

@SpringBootApplication
@Import(SolidblocksApplicationConfiguration::class)
class SolidblocksBackendApplication

fun main(args: Array<String>) {
    runApplication<SolidblocksBackendApplication>(*args)
}
