package de.solidblocks.cloud.controller.service.model

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import io.swagger.v3.oas.annotations.media.DiscriminatorMapping
import io.swagger.v3.oas.annotations.media.Schema

@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.EXISTING_PROPERTY,
    property = "type",
    visible = true,
)
@JsonSubTypes(
    JsonSubTypes.Type(value = RequiredValidator::class, name = "required"),
    JsonSubTypes.Type(value = LengthValidator::class, name = "length"),
    JsonSubTypes.Type(value = RegexValidator::class, name = "regex"),
    JsonSubTypes.Type(value = RangeValidator::class, name = "range"),
)
@Schema(
    discriminatorProperty = "type",
    discriminatorMapping = [
        DiscriminatorMapping(value = "required", schema = RequiredValidator::class),
        DiscriminatorMapping(value = "length", schema = LengthValidator::class),
        DiscriminatorMapping(value = "regex", schema = RegexValidator::class),
        DiscriminatorMapping(value = "range", schema = RangeValidator::class),
    ],
)
sealed class Validator {
    abstract val type: String

    @get:JsonIgnore
    open val abortOnError: Boolean = false

    /**
     * The error [value] of [attribute] has, or null. The error is bound to [attribute], so the
     * console shows it under its field; the message names [label], the name the reader knows the
     * field by, such as an option's title.
     */
    abstract fun validate(
        attribute: String,
        value: Any?,
        label: String = attribute,
    ): ErrorMessage?
}

fun List<Validator>.validate(
    attribute: String,
    value: Any?,
    label: String = attribute,
): List<ErrorMessage> {
    val errors = mutableListOf<ErrorMessage>()
    for (validator in this) {
        val error = validator.validate(attribute, value, label) ?: continue
        errors.add(error)
        if (validator.abortOnError) break
    }
    return errors
}

class LengthValidator(
    val min: Int? = null,
    val max: Int? = null,
) : Validator() {
    override val type = "length"

    override fun validate(
        attribute: String,
        value: Any?,
        label: String,
    ): ErrorMessage? {
        val length = (value as? String)?.length ?: return null
        return when {
            min != null && length < min ->
                ErrorMessage(
                    ErrorCodes.MIN_LENGTH,
                    attribute,
                    "'$label' must be at least $min characters",
                )

            max != null && length > max ->
                ErrorMessage(
                    ErrorCodes.MAX_LENGTH,
                    attribute,
                    "'$label' must be at most $max characters",
                )

            else -> null
        }
    }
}

class RequiredValidator : Validator() {
    override val type = "required"

    override val abortOnError = true

    override fun validate(
        attribute: String,
        value: Any?,
        label: String,
    ): ErrorMessage? =
        when {
            value == null || value.toString().isBlank() ->
                ErrorMessage(
                    ErrorCodes.REQUIRED,
                    attribute,
                    "'$label' is required",
                )

            else -> null
        }
}

class RegexValidator(
    val pattern: String,
    val message: String,
) : Validator() {
    override val type = "regex"

    // compiled once: the pattern is fixed at construction. Private, so the console sees the
    // pattern text and not the compiled form.
    private val regex by lazy { Regex(pattern) }

    override fun validate(
        attribute: String,
        value: Any?,
        label: String,
    ): ErrorMessage? {
        val string = value as? String ?: return null
        return if (regex.matches(string)) null else ErrorMessage(ErrorCodes.PATTERN, attribute, message)
    }
}

/**
 * Bounds a number, whether it arrives as one or as the text a form field holds. A value that is
 * neither is reported rather than skipped: a range says the attribute is numeric, so a port of
 * `"abc"` is no port at all. Null and blank are left to [RequiredValidator].
 */
class RangeValidator(
    val min: Int? = null,
    val max: Int? = null,
) : Validator() {
    override val type = "range"

    override fun validate(
        attribute: String,
        value: Any?,
        label: String,
    ): ErrorMessage? {
        val number =
            when (value) {
                null -> return null
                is Number -> value.toLong()
                is String -> {
                    if (value.isBlank()) return null
                    value.trim().toLongOrNull() ?: return notANumber(attribute, label)
                }

                else -> return notANumber(attribute, label)
            }

        return when {
            min != null && number < min -> ErrorMessage(ErrorCodes.MIN, attribute, "'$label' must be at least $min")
            max != null && number > max -> ErrorMessage(ErrorCodes.MAX, attribute, "'$label' must be at most $max")
            else -> null
        }
    }

    private fun notANumber(
        attribute: String,
        label: String,
    ) = ErrorMessage(ErrorCodes.INVALID_VALUE, attribute, "'$label' must be a number")
}
