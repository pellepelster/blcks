package de.solidblocks.cloud.backend.service.model

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import de.solidblocks.cloud.backend.error.ErrorMessage
import io.swagger.v3.oas.annotations.media.DiscriminatorMapping
import io.swagger.v3.oas.annotations.media.Schema

/**
 * A declarative validation rule carried by a [ConfigurationOption]. Serialized to the frontend (the
 * `type` discriminator selects the subtype) so the same rule drives client-side early feedback, and
 * executed server-side through [ConfigurationOption.validate]. Values whose type the rule does not
 * apply to are skipped, so a rule attached to the wrong control is simply a no-op.
 */
@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.EXISTING_PROPERTY,
    property = "type",
    visible = true,
)
@JsonSubTypes(
    JsonSubTypes.Type(value = LengthValidator::class, name = "length"),
    JsonSubTypes.Type(value = RegexValidator::class, name = "regex"),
    JsonSubTypes.Type(value = RangeValidator::class, name = "range"),
)
@Schema(
    discriminatorProperty = "type",
    discriminatorMapping = [
        DiscriminatorMapping(value = "length", schema = LengthValidator::class),
        DiscriminatorMapping(value = "regex", schema = RegexValidator::class),
        DiscriminatorMapping(value = "range", schema = RangeValidator::class),
    ],
)
sealed class Validator {
    abstract val type: String

    /** A field error for [attribute] when [value] is invalid, or `null` when valid (or not applicable). */
    abstract fun validate(
        attribute: String,
        value: Any?,
    ): ErrorMessage?
}

/** Bounds the length of a string value. Either bound may be omitted. */
class LengthValidator(
    val min: Int? = null,
    val max: Int? = null,
) : Validator() {
    override val type = "length"

    override fun validate(
        attribute: String,
        value: Any?,
    ): ErrorMessage? {
        val length = (value as? String)?.length ?: return null
        return when {
            min != null && length < min -> ErrorMessage("MIN_LENGTH", attribute, "'$attribute' must be at least $min characters")
            max != null && length > max -> ErrorMessage("MAX_LENGTH", attribute, "'$attribute' must be at most $max characters")
            else -> null
        }
    }
}

/** Requires a string value to fully match [pattern], reporting [message] when it does not. */
class RegexValidator(
    val pattern: String,
    val message: String,
) : Validator() {
    override val type = "regex"

    override fun validate(
        attribute: String,
        value: Any?,
    ): ErrorMessage? {
        val string = value as? String ?: return null
        return if (Regex(pattern).matches(string)) null else ErrorMessage("PATTERN", attribute, message)
    }
}

/** Bounds a numeric value (posted as the entered string). Either bound may be omitted. */
class RangeValidator(
    val min: Int? = null,
    val max: Int? = null,
) : Validator() {
    override val type = "range"

    override fun validate(
        attribute: String,
        value: Any?,
    ): ErrorMessage? {
        val number = (value as? String)?.toIntOrNull() ?: return null
        return when {
            min != null && number < min -> ErrorMessage("MIN", attribute, "'$attribute' must be at least $min")
            max != null && number > max -> ErrorMessage("MAX", attribute, "'$attribute' must be at most $max")
            else -> null
        }
    }
}
