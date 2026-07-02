package de.solidblocks.cloud.model

import com.github.f4b6a3.uuid.UuidCreator
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.random.Random

object ModelConstants {
    private val resourceIdCharPool: List<Char> = ('a'..'z') + ('0'..'9')

    fun modelNow(): LocalDateTime = LocalDateTime.now(ZoneId.of("UTC"))

    fun newId(): UUID = UuidCreator.getTimeOrderedEpoch()

    fun newResourceId(): String = (1..12).map { resourceIdCharPool[Random.nextInt(0, resourceIdCharPool.size)] }.joinToString("")

    const val DEFAULT_ENVIRONMENT_NAME = "default"
}
