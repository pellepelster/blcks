package de.solidblocks.cloud.backend.user

import de.solidblocks.cloud.backend.error.throwIfInvalid
import de.solidblocks.cloud.backend.validation.validateName
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.User
import de.solidblocks.cloud.model.UserRepository
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.UserResourceId
import org.springframework.stereotype.Service

@Service
class UserService(
    private val userRepository: UserRepository,
) {
    fun validate(name: String) = validateName(name)

    fun addUser(
        name: String,
        keycloakSub: String,
        tenant: TenantId,
        resourceId: UserResourceId = UserResourceId(ModelConstants.newResourceId()),
    ): User {
        validate(name).throwIfInvalid()
        return userRepository.create(name, keycloakSub, tenant, resourceId)
    }

    fun hasUser(
        tenant: TenantId,
        name: String,
    ): Boolean = userRepository.hasUser(tenant, name)

    fun hasUserBySub(keycloakSub: String): Boolean = userRepository.hasUserBySub(keycloakSub)

    fun getBySub(keycloakSub: String): User? = userRepository.getBySub(keycloakSub)
}
