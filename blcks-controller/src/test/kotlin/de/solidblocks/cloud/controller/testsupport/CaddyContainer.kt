package de.solidblocks.cloud.controller.testsupport

import org.testcontainers.containers.BindMode
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import java.nio.file.Path

/** Where the s3 storage root is mounted inside the caddy container. */
const val CONTAINER_PAGES_ROOT = "/srv/pages"

/** Where the platform's static file directory is mounted inside the caddy container. */
const val CONTAINER_STATIC_ROOT = "/srv/static"

/** Caddy's admin api port, the one the manager configures the running server through. */
const val CADDY_ADMIN_PORT = 2019

/**
 * A caddy that starts with nothing but its admin api enabled, so a test drives the whole
 * configuration through [de.solidblocks.cloud.backend.caddy.CaddyManager] the way the application
 * does. The admin api is bound to all interfaces (with the origin check relaxed) because it is
 * reached from outside the container.
 *
 * [pagesRoot] is mounted read only: caddy serves what the storage backend wrote, and a test that
 * could write through the mount would prove nothing about the path the application takes.
 * [staticRoot], if given, is mounted the same way at [CONTAINER_STATIC_ROOT] - the platform's own
 * static files, which an environment puts there with the `blcks_static` ansible role.
 */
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
