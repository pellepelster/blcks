package de.solidblocks.cloud.controller.testsupport

import org.testcontainers.containers.BindMode
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import java.nio.file.Path

const val CONTAINER_PAGES_ROOT = "/srv/pages"

const val CONTAINER_STATIC_ROOT = "/srv/static"

const val CADDY_ADMIN_PORT = 2019

fun caddyContainer(
    pagesRoot: Path,
    accessToHost: Boolean = false,
    staticRoot: Path? = null,
): GenericContainer<*> =
    GenericContainer("caddy:latest")
        .withCommand(
            "sh",
            "-c",
            """printf "{\n\tadmin 0.0.0.0:$CADDY_ADMIN_PORT {\n\t\torigins localhost 127.0.0.1\n\t}\n}\n" > /etc/caddy/Caddyfile && caddy run --config /etc/caddy/Caddyfile""",
        ).withExposedPorts(CADDY_ADMIN_PORT, 80)
        .apply { if (accessToHost) withAccessToHost(true) }
        .withFileSystemBind(pagesRoot.toString(), CONTAINER_PAGES_ROOT, BindMode.READ_ONLY)
        .apply {
            staticRoot?.let { withFileSystemBind(it.toString(), CONTAINER_STATIC_ROOT, BindMode.READ_ONLY) }
        }.waitingFor(Wait.forHttp("/config/").forPort(CADDY_ADMIN_PORT))
