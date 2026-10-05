package de.solidblocks.cloud.model.status

import de.solidblocks.cloud.model.references.NamedResourceEntityReference
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.reflect.KClass

private val logger = KotlinLogging.logger {}

@Suppress("ktlint:standard:enum-entry-name-case")
enum class StatusTone {
    ok,

    pending,

    working,

    waiting,
    error,
    unknown,
}

interface EntityStatusValue {
    val tone: StatusTone

    val isError: Boolean get() = tone == StatusTone.error

    val isReady: Boolean get() = tone == StatusTone.ok
}

interface HasEntityStatus<S> where S : Enum<S>, S : EntityStatusValue {
    val statusType: KClass<S>
}

fun <S> statusValueOf(
    type: Class<S>,
    value: String,
): S? where S : Enum<S>, S : EntityStatusValue =
    type.enumConstants.firstOrNull { it.name == value }
        ?: null.also { logger.warn { "stored status '$value' is not a ${type.simpleName}" } }

class ParentStatusReference<S>(
    val reference: NamedResourceEntityReference<*, *, *>,
    private val statusType: KClass<S>,
) where S : Enum<S>, S : EntityStatusValue {
    fun statusOf(value: String): EntityStatusValue? = statusValueOf(statusType.java, value)
}

fun <R, S> R.asStatusParent(): ParentStatusReference<S>
    where R : NamedResourceEntityReference<*, *, *>,
          R : HasEntityStatus<S>,
          S : Enum<S>,
          S : EntityStatusValue =
    ParentStatusReference(this, statusType)
