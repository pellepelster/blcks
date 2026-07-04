package de.solidblocks.cloud.backend.validation

import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.backend.service.model.LengthValidator
import de.solidblocks.cloud.backend.service.model.RegexValidator
import de.solidblocks.cloud.backend.service.model.RequiredValidator
import de.solidblocks.cloud.backend.service.model.Validator
import de.solidblocks.cloud.backend.service.model.validate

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
