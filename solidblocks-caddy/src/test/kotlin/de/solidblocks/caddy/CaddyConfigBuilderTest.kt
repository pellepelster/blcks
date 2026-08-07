package de.solidblocks.caddy

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import de.solidblocks.caddy.model.CaddyConfig
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class CaddyConfigBuilderTest {
    private val mapper = jacksonObjectMapper()

    @Test
    fun `builds and serializes the caddy json structure`() {
        val config =
            caddyConfig {
                server("pages") {
                    listen(":80")
                    route {
                        host("blog.blcks.local")
                        fileServer(root = "/srv/pages/blog", indexNames = listOf("index.html"))
                        terminal()
                    }
                    route {
                        path("/health")
                        respond(200, "ok")
                    }
                    route {
                        reverseProxy("backend:8080")
                    }
                }
            }

        val expected =
            """
            {
              "apps": {
                "http": {
                  "servers": {
                    "pages": {
                      "listen": [":80"],
                      "routes": [
                        {
                          "match": [{ "host": ["blog.blcks.local"] }],
                          "handle": [
                            {
                              "handler": "file_server",
                              "root": "/srv/pages/blog",
                              "index_names": ["index.html"]
                            }
                          ],
                          "terminal": true
                        },
                        {
                          "match": [{ "path": ["/health"] }],
                          "handle": [{ "handler": "static_response", "status_code": 200, "body": "ok" }]
                        },
                        {
                          "handle": [{ "handler": "reverse_proxy", "upstreams": [{ "dial": "backend:8080" }] }]
                        }
                      ]
                    }
                  }
                }
              }
            }
            """.trimIndent()

        mapper.readTree(mapper.writeValueAsString(config)) shouldBe mapper.readTree(expected)
    }

    @Test
    fun `serialized config round-trips through deserialization`() {
        val config =
            caddyConfig {
                server("pages") {
                    listen(":80", ":8080")
                    route {
                        host("a.blcks.local", "b.blcks.local")
                        fileServer(root = "/srv/pages/a")
                    }
                    route { respond(404, "not found") }
                }
            }

        val json = mapper.writeValueAsString(config)

        mapper.readValue(json, CaddyConfig::class.java) shouldBe config
    }

    @Test
    fun `a server requires a listen address`() {
        shouldThrow<IllegalArgumentException> {
            caddyConfig {
                server("pages") {
                    route { respond(200) }
                }
            }
        }
    }

    @Test
    fun `a route requires a handler`() {
        shouldThrow<IllegalArgumentException> {
            caddyConfig {
                server("pages") {
                    listen(":80")
                    route { host("a.blcks.local") }
                }
            }
        }
    }
}
