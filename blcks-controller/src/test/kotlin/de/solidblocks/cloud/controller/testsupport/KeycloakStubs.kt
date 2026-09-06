package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.keycloak.KeycloakManager
import org.mockito.Mockito.doNothing
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.`when`
import java.util.UUID

/**
 * Lets a registration run against the mocked [KeycloakManager] the test context supplies: creating
 * the user and the group are the only calls the path makes, and it only needs their ids back.
 *
 * Returns the subject the user was created with, which is what a token has to carry for the jwt
 * converter to resolve that user again.
 */
fun KeycloakManager.stubRegistration(subject: String = UUID.randomUUID().toString()): String {
    `when`(createUser(anyArg(), anyArg(), anyArg())).thenReturn(subject)
    `when`(createActiveUser(anyArg(), anyArg(), anyArg(), anyArg())).thenReturn(subject)
    `when`(createGroup(anyArg(), anyArg())).thenReturn(UUID.randomUUID().toString())
    return subject
}

/** Sending the activation email fails the way it does when the mail server is down. */
fun KeycloakManager.stubFailingRegistrationEmail() {
    doThrow(RuntimeException("the mail server refused the connection")).`when`(this).sendRegistrationEmail(anyArg())
}

/**
 * Sending the activation email succeeds, which is what an unstubbed mock does anyway. Undoes
 * [stubFailingRegistrationEmail] on the mock the tests of a context share.
 */
fun KeycloakManager.stubWorkingRegistrationEmail() {
    doNothing().`when`(this).sendRegistrationEmail(anyArg())
}
