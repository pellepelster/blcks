package io.pelle.blcks.backend.info

import io.pelle.blcks.backend.info.model.InfoResponse
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1")
class InfoController {

	@GetMapping(value = ["/info"], produces = [MediaType.APPLICATION_JSON_VALUE])
	fun getInfo(): InfoResponse = InfoResponse("hello world")
}
