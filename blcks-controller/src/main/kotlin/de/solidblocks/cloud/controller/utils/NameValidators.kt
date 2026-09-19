package de.solidblocks.cloud.controller.utils

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.EntityName
import de.solidblocks.cloud.controller.service.model.LengthValidator
import de.solidblocks.cloud.controller.service.model.RegexValidator
import de.solidblocks.cloud.controller.service.model.RequiredValidator
import de.solidblocks.cloud.controller.service.model.Validator
import de.solidblocks.cloud.controller.service.model.validate

/**
 * What a name a user may type has to look like. Stricter than the model's
 * [de.solidblocks.base.entities.EntityName.VALID_NAME], which only rules out what would break the
 * `srn` permission grammar: these rules also keep names lowercase, hyphen-separated and readable,
 * because they end up in host and bucket names. A name reaching the model through the API satisfies
 * both; the model accepts more, so older rows stay readable.
 */
val nameValidators: List<Validator> =
    listOf(
        RequiredValidator(),
        LengthValidator(min = 3, max = 64),
        RegexValidator(
            "[a-z][a-z0-9-]*",
            "must start with a letter and contain only lowercase letters, digits and hyphens",
        ),
    )

fun validateName(name: String): List<ErrorMessage> = nameValidators.validate("name", name)

/**
 * The model's own name rule as a validation error on [field], for an endpoint that takes a name
 * verbatim rather than through [nameValidators]: the admin endpoints, and the device name a machine
 * proposes. Without it the write path refuses the name as a broken invariant and answers 500.
 */
fun validateEntityName(
    field: String,
    name: String,
): List<ErrorMessage> =
    if (EntityName.isValid(name)) {
        emptyList()
    } else {
        listOf(
            ErrorMessage(
                ErrorCodes.PATTERN,
                field,
                "'$field' must start with a letter or a digit and contain only letters, digits, dots, " +
                    "underscores and hyphens, at most 255 characters",
            ),
        )
    }

/**
 * What an optional line of prose a user may type has to look like: short enough for the column
 * that holds it, and nothing else. There is no [RequiredValidator], and [LengthValidator] passes a
 * null value, so a field that was not given raises no error.
 */
val descriptionValidators: List<Validator> = listOf(LengthValidator(max = 256))

fun validateDescription(
    field: String,
    description: String?,
): List<ErrorMessage> = descriptionValidators.validate(field, description)
