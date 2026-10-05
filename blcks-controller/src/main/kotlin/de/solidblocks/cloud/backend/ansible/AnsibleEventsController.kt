package de.solidblocks.cloud.backend.ansible

import de.solidblocks.cloud.ansible.events.AnsibleEventParser
import de.solidblocks.cloud.backend.security.SolidblocksServerPrincipal
import io.swagger.v3.oas.annotations.Hidden
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@Hidden
@RestController
@RequestMapping("/api/v1")
class AnsibleEventsController(
    private val ansibleEventsService: AnsibleEventsService,
) {
    @PostMapping("/ansible/events", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun receive(
        @AuthenticationPrincipal principal: SolidblocksServerPrincipal,
        @RequestBody body: String,
    ) {
        val envelope =
            try {
                AnsibleEventParser.parse(body)
            } catch (e: IllegalArgumentException) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unparseable ansible event", e)
            }

        ansibleEventsService.handle(principal.server, principal.serverName, envelope.event, envelope.meta, body)
    }
}
