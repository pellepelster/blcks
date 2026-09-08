package de.solidblocks.cloud.controller.utils

import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.DomainName
import de.solidblocks.cloud.controller.service.model.LengthValidator
import de.solidblocks.cloud.controller.service.model.RegexValidator
import de.solidblocks.cloud.controller.service.model.RequiredValidator
import de.solidblocks.cloud.controller.service.model.Validator
import de.solidblocks.cloud.controller.service.model.validate

val domainNameValidators: List<Validator> =
    listOf(
        RequiredValidator(),
        LengthValidator(min = 4, max = 253),
        RegexValidator(
            DomainName.VALID_DOMAIN.pattern,
            "must be a domain name of lowercase letters, digits and hyphens, e.g. 'example.com'",
        ),
    )

fun validateDomainName(name: String): List<ErrorMessage> = domainNameValidators.validate("name", name)
