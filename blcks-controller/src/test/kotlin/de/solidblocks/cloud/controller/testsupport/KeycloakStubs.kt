package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.keycloak.KeycloakManager
import org.mockito.Mockito.doNothing
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.`when`
import java.util.UUID

fun KeycloakManager.stubRegistration(subject: String = UUID.randomUUID().toString()): String {
    `when`(createUser(anyArg(), anyArg(), anyArg())).thenReturn(subject)
    `when`(createActiveUser(anyArg(), anyArg(), anyArg(), anyArg())).thenReturn(subject)
    `when`(createGroup(anyArg(), anyArg())).thenReturn(UUID.randomUUID().toString())
    return subject
}

fun KeycloakManager.stubFailingRegistrationEmail() {
    doThrow(RuntimeException("the mail server refused the connection")).`when`(this).sendRegistrationEmail(anyArg())
}

fun KeycloakManager.stubWorkingRegistrationEmail() {
    doNothing().`when`(this).sendRegistrationEmail(anyArg())
}
