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
 * What a name a user may type has to look like. Deliberately stricter than the model's
 * [de.solidblocks.base.entities.EntityName.VALID_NAME], which only rules out what would
 * break the `srn` permission grammar and is the last-resort guard on the write path: these rules
 * additionally keep names lowercase, hyphen-separated and long enough to be readable, because
 * they end up in host names and bucket names. Every name reaching the model through the API
 * therefore satisfies both; the model accepts more so it can keep older rows readable.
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
 * verbatim rather than through [nameValidators] - the admin endpoints, and the device name a
 * machine proposes for itself. Without it the name is first refused on the write path, which is
 * a broken invariant there and answers 500.
 */
fun validateEntityName(
    field: String,
    name: String,
): List<ErrorMessage> =
    if (EntityName.isValid(name)) {
        emptyList()
    } else {
        listOf(ErrorMessage(ErrorCodes.PATTERN, field, "'$field' must match ${EntityName.VALID_NAME.pattern}"))
    }
