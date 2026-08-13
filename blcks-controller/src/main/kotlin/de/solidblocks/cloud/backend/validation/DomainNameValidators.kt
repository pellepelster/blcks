package de.solidblocks.cloud.backend.validation

import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.backend.service.model.LengthValidator
import de.solidblocks.cloud.backend.service.model.RegexValidator
import de.solidblocks.cloud.backend.service.model.RequiredValidator
import de.solidblocks.cloud.backend.service.model.Validator
import de.solidblocks.cloud.backend.service.model.validate
import de.solidblocks.cloud.model.entities.DomainName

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
