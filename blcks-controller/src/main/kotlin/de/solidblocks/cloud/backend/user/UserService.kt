package de.solidblocks.cloud.backend.user

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.UserResourceId
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateName
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.User
import de.solidblocks.cloud.model.UserRepository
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

    fun getBySub(keycloakSub: String): User? = userRepository.getBySub(keycloakSub)
}
