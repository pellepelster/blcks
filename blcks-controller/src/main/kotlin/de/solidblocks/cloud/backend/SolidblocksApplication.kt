package de.solidblocks.cloud.backend

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Import

// The web layer is moving to de.solidblocks.cloud.controller; both roots are scanned
// until the move is finished, so a relocated controller keeps being registered.
@SpringBootApplication(scanBasePackages = ["de.solidblocks.cloud.backend", "de.solidblocks.cloud.controller"])
@Import(SolidblocksApplicationConfiguration::class)
class SolidblocksBackendApplication

fun main(args: Array<String>) {
    runApplication<SolidblocksBackendApplication>(*args)
}
