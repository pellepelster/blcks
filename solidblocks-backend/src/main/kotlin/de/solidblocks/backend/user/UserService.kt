package de.solidblocks.backend.user

import de.solidblocks.backend.error.ErrorMessage
import de.solidblocks.model.User
import de.solidblocks.model.UserRepository
import de.solidblocks.model.entities.EntityName
import org.springframework.stereotype.Service

/** Owns the `User` entity; the only code that talks to [UserRepository]. */
@Service
class UserService(
    private val userRepository: UserRepository,
) {
    /** Validates the user/tenant name; returns the collected field errors, if any. */
    fun validateName(name: String): List<ErrorMessage> =
        buildList {
            if (name.isBlank()) {
                add(ErrorMessage("MISSING_NAME", "name", "name must not be blank"))
            } else if (!EntityName.VALID_NAME.matches(name)) {
                add(ErrorMessage("INVALID_NAME", "name", "name must match ${EntityName.VALID_NAME.pattern}"))
            }
        }

    fun addUser(
        name: String,
        keycloakSub: String,
    ): User = userRepository.addUser(name, keycloakSub)

    fun hasUser(name: String): Boolean = userRepository.hasUser(name)

    fun hasUserBySub(keycloakSub: String): Boolean = userRepository.hasUserBySub(keycloakSub)
}
