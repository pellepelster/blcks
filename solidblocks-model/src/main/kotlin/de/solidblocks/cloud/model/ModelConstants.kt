package de.solidblocks.cloud.model

import com.github.f4b6a3.uuid.UuidCreator
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.random.Random

object ModelConstants {
    private val resourceIdCharPool: List<Char> = ('a'..'z') + ('0'..'9')

    fun modelNow(): LocalDateTime = LocalDateTime.now(ZoneId.of("UTC"))

    /** Generates a time-ordered (UUIDv7) primary key for a new entity row. */
    fun newId(): UUID = UuidCreator.getTimeOrderedEpoch()

    /** Generates a short, human-facing resource id (12 lowercase alphanumerics). */
    fun newResourceId(): String = (1..12).map { resourceIdCharPool[Random.nextInt(0, resourceIdCharPool.size)] }.joinToString("")
}
