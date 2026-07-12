package de.solidblocks.cloud.backend.ansible

import de.solidblocks.cloud.ansible.events.AnsibleEvent
import de.solidblocks.cloud.backend.security.SolidblocksAnsiblePrincipal
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

class AnsibleEventsControllerTest {
    private val ansibleEventsService = mock(AnsibleEventsService::class.java)
    private val controller = AnsibleEventsController(ansibleEventsService)
    private val principal = SolidblocksAnsiblePrincipal(ServerId(UUID.randomUUID()), ServerName("web-1"))

    @Test
    fun `parses the event and hands it to the service attributed to the calling server`() {
        controller.receive(
            principal,
            """{"meta": {"server-id": "123"}, "event": {"event": "ok", "host": "10.0.0.5", "task": "Update", "changed": true}}""",
        )

        verify(ansibleEventsService).handle(
            principal.server,
            principal.serverName,
            AnsibleEvent.Ok("10.0.0.5", "Update", changed = true),
            mapOf("server-id" to "123"),
        )
    }

    @Test
    fun `rejects an unparseable body with bad request`() {
        val exception =
            shouldThrow<ResponseStatusException> {
                controller.receive(principal, "not json")
            }

        exception.statusCode shouldBe HttpStatus.BAD_REQUEST
        verifyNoInteractions(ansibleEventsService)
    }

    @Test
    fun `rejects an unknown event type with bad request`() {
        val exception =
            shouldThrow<ResponseStatusException> {
                controller.receive(principal, """{"meta": {}, "event": {"event": "does-not-exist"}}""")
            }

        exception.statusCode shouldBe HttpStatus.BAD_REQUEST
        verifyNoInteractions(ansibleEventsService)
    }
}
