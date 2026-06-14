package de.solidblocks.model

import com.github.f4b6a3.uuid.UuidCreator
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

object ModelConstants {
    fun modelNow(): LocalDateTime = LocalDateTime.now(ZoneId.of("UTC"))

    /** Generates a time-ordered (UUIDv7) primary key for a new entity row. */
    fun newId(): UUID = UuidCreator.getTimeOrderedEpoch()
}
