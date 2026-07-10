package de.solidblocks.cloud.ansible

import java.net.JarURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path

object BundledAnsibleCollections {
    private const val MARKER = "ansible_collections/blcks/cloud/galaxy.yml"

    /** Directory containing `ansible_collections/`, usable as ANSIBLE_COLLECTIONS_PATH. */
    val root: Path by lazy { resolve() }

    private fun resolve(): Path {
        val url =
            BundledAnsibleCollections::class.java.classLoader.getResource(MARKER)
                ?: error("bundled ansible collections not found on classpath ('$MARKER')")

        return when (url.protocol) {
            "file" ->
                Path
                    .of(url.toURI())
                    .parent.parent.parent.parent
            "jar" -> extractFromJar(url)
            else -> error("unsupported classpath protocol '${url.protocol}'")
        }
    }

    private fun extractFromJar(url: URL): Path {
        val target = Files.createTempDirectory("blcks-ansible-collections-")
        Runtime.getRuntime().addShutdownHook(Thread { target.toFile().deleteRecursively() })

        val connection = (url.openConnection() as JarURLConnection).apply { useCaches = false }
        connection.jarFile.use { jar ->
            jar
                .entries()
                .asSequence()
                .filter { !it.isDirectory && it.name.startsWith("ansible_collections/") }
                .forEach { entry ->
                    val out = target.resolve(entry.name).normalize()
                    check(out.startsWith(target)) { "illegal jar entry '${entry.name}'" }
                    Files.createDirectories(out.parent)
                    jar.getInputStream(entry).use { Files.copy(it, out) }
                }
        }

        return target
    }
}
