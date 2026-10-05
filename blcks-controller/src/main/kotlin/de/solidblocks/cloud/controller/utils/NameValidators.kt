package de.solidblocks.cloud.controller.utils

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.EntityName
import de.solidblocks.cloud.controller.service.model.LengthValidator
import de.solidblocks.cloud.controller.service.model.RegexValidator
import de.solidblocks.cloud.controller.service.model.RequiredValidator
import de.solidblocks.cloud.controller.service.model.Validator
import de.solidblocks.cloud.controller.service.model.validate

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

val descriptionValidators: List<Validator> = listOf(LengthValidator(max = 256))

fun validateDescription(
    field: String,
    description: String?,
): List<ErrorMessage> = descriptionValidators.validate(field, description)
