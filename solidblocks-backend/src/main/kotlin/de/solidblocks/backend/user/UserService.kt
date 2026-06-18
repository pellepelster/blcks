package de.solidblocks.backend.user

import de.solidblocks.backend.error.ErrorMessage
import de.solidblocks.backend.validation.nameErrors
import de.solidblocks.backend.validation.requireValidName
import de.solidblocks.model.User
import de.solidblocks.model.UserRepository
import de.solidblocks.model.entities.TenantId
import org.springframework.stereotype.Service

/** Owns the `User` entity; the only code that talks to [UserRepository]. */
@Service
class UserService(
    private val userRepository: UserRepository,
) {
    /** Validates the user name with the shared name rules; returns the field errors, if any. */
    fun validateName(name: String): List<ErrorMessage> = nameErrors(name)

    fun addUser(
        name: String,
        keycloakSub: String,
        tenant: TenantId,
    ): User {
        // safety net: callers must validate the name first (see validateName)
        requireValidName(name)
        return userRepository.create(name, keycloakSub, tenant)
    }

    fun hasUser(name: String): Boolean = userRepository.hasUser(name)

    fun hasUserBySub(keycloakSub: String): Boolean = userRepository.hasUserBySub(keycloakSub)
}
