package de.solidblocks.backend

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class SolidblocksBackendApplication

fun main(args: Array<String>) {
    runApplication<SolidblocksBackendApplication>(*args)
}
