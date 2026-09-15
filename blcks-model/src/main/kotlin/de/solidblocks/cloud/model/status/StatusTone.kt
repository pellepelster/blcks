package de.solidblocks.cloud.model.status

import de.solidblocks.cloud.model.references.NamedResourceEntityReference
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.reflect.KClass

private val logger = KotlinLogging.logger {}

/**
 * The coarse classification every entity-specific status enum maps onto. Statuses differ per
 * entity, but what has to reason about one without knowing the entity - job gating, activity log
 * severity, the colour the frontend paints - needs only this.
 *
 * [pending] and [working] are apart: a diff that found changes leaves work to do, an apply that
 * runs is work being done now.
 */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class StatusTone {
    ok,

    /** Work is outstanding, and nothing is doing it yet. */
    pending,

    /** Work is happening right now. */
    working,

    /**
     * Work cannot start, because the entity above has not reconciled yet. [pending] is work this
     * entity holds, this is work another entity holds. Only a job that gates on a parent records
     * it; see `BaseEntityJob.onParentNotReady`.
     */
    waiting,
    error,
    unknown,
}

/** Implemented by every entity-specific status enum, so it can be read without knowing the entity. */
interface EntityStatusValue {
    val tone: StatusTone

    val isError: Boolean get() = tone == StatusTone.error

    val isReady: Boolean get() = tone == StatusTone.ok
}

/**
 * Binds an entity to the one status enum written for it. `entity_status` is a single table keyed by
 * a bare uuid, so nothing at the storage layer stops a writer recording a value the reader cannot
 * parse; this typing is what keeps the two ends in agreement.
 */
interface HasEntityStatus<S> where S : Enum<S>, S : EntityStatusValue {
    val statusType: KClass<S>
}

/** Resolves a stored status name against [type]. A value from another enum is a bug, so it is logged. */
fun <S> statusValueOf(
    type: Class<S>,
    value: String,
): S? where S : Enum<S>, S : EntityStatusValue =
    type.enumConstants.firstOrNull { it.name == value }
        ?: null.also { logger.warn { "stored status '$value' is not a ${type.simpleName}" } }

/**
 * A parent reference paired with its status enum. A job gates on a parent whose entity type it has
 * no static handle on, so the enum travels with the reference; [statusOf] keeps the type parameter
 * off the call site.
 */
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
