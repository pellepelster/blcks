package de.solidblocks.cloud.backend.validation

import de.solidblocks.cloud.backend.error.ErrorMessage
import de.solidblocks.cloud.backend.service.model.LengthValidator
import de.solidblocks.cloud.backend.service.model.RegexValidator
import de.solidblocks.cloud.backend.service.model.Validator

/**
 * Shared validation rules for a user-facing entity name (a service, user or tenant name): 3–64
 * characters, starting with a letter and containing only lowercase letters, digits and hyphens.
 *
 * Reused both as the declarative validators on the service-creation `name` option
 * (`ServiceManagerRegistry.nameOption`) — where they also drive client-side feedback — and by
 * `UserService.validateName` for registration. These rules are stricter than the persistence-layer
 * `EntityName.VALID_NAME` invariant, which remains the backstop.
 */
val nameValidators: List<Validator> =
    listOf(
        LengthValidator(min = 3, max = 64),
        RegexValidator(
            "[a-z][a-z0-9-]*",
            "must start with a letter and contain only lowercase letters, digits and hyphens",
        ),
    )

/**
 * Validates [name] against [nameValidators]; a blank name is reported as the missing-name error.
 * Returns the collected field errors (empty list = valid). Each entity service's `validateName`
 * delegates here so user, tenant and service names share one rule.
 */
fun nameErrors(name: String): List<ErrorMessage> =
    if (name.isBlank()) {
        listOf(ErrorMessage("MISSING_NAME", "name", "name must not be blank"))
    } else {
        nameValidators.mapNotNull { it.validate("name", name) }
    }

/**
 * Safety net for persistence calls: throws [IllegalArgumentException] when [name] is invalid, i.e. a
 * caller reached the repository without first running the service's `validateName`. The normal flow
 * validates up front and surfaces the errors to the client; this only catches programming mistakes.
 */
fun requireValidName(name: String) {
    val errors = nameErrors(name)
    require(errors.isEmpty()) {
        "name '$name' must be validated before persisting: ${errors.joinToString { it.message }}"
    }
}
