package de.solidblocks.cloud.model

import com.github.f4b6a3.uuid.UuidCreator
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.random.Random

object ModelConstants {
    private val resourceIdCharPool: List<Char> = ('a'..'z') + ('0'..'9')

    // Truncated to microseconds — Postgres timestamptz precision — so in-memory
    // entities compare equal to their re-read counterparts.
    fun modelNow(): OffsetDateTime = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS)

    fun newId(): UUID = UuidCreator.getTimeOrderedEpoch()

    fun newResourceId(): String =
        (1..12).map { resourceIdCharPool[Random.nextInt(0, resourceIdCharPool.size)] }.joinToString("")

    const val DEFAULT_ENVIRONMENT_NAME = "default"

    const val DEFAULT_RESOURCE_GROUP_NAME = "default"
}
