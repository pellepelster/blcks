package de.solidblocks.cloud.controller.service

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Archives are built here rather than checked in; the test resources hold no binary fixtures. */
internal fun zipBytes(vararg entries: Pair<String, String>): ByteArray {
    val bytes = ByteArrayOutputStream()

    ZipOutputStream(bytes).use { zip ->
        entries.forEach { (name, content) ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray())
            zip.closeEntry()
        }
    }

    return bytes.toByteArray()
}

internal fun zip(vararg entries: Pair<String, String>): InputStream = ByteArrayInputStream(zipBytes(*entries))

internal fun manifest(vararg attributes: Pair<String, String>) =
    (listOf("Manifest-Version: 1.0") + attributes.map { "${it.first}: ${it.second}" })
        .joinToString(separator = "\r\n", postfix = "\r\n\r\n")

/** A jar a java-spring service will accept: its manifest names a main class. */
internal fun executableJarBytes(marker: String = "bytecode") =
    zipBytes(
        "META-INF/MANIFEST.MF" to manifest("Main-Class" to "com.example.Application"),
        "com/example/Application.class" to marker,
    )

/** A `distZip` archive a java-spring service will accept. */
internal fun distributionZipBytes(name: String = "myapp") =
    zipBytes(
        "$name-1.2.3/bin/$name" to "#!/bin/sh",
        "$name-1.2.3/bin/$name.bat" to "@echo off",
        "$name-1.2.3/lib/$name-1.2.3.jar" to "jar",
    )
