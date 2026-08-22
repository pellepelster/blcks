package de.solidblocks.cloud.ansible

import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.utils.runProcess
import io.kotest.matchers.shouldBe
import kotlin.io.path.absolutePathString

/** Runs [command] on [vm] over ssh, asserting success and returning the trimmed stdout. */
fun ssh(
    vm: LibvirtWrapper.LibVirtVm,
    command: String,
): String {
    val result =
        runProcess(
            listOf(
                "ssh",
                "-i",
                vm.sshPrivateKeyFile.absolutePathString(),
                "-o",
                "BatchMode=yes",
                "-o",
                "StrictHostKeyChecking=no",
                "-o",
                "UserKnownHostsFile=/dev/null",
                "${vm.user}@${vm.ip}",
                command,
            ),
        )
    result.exitCode shouldBe 0
    return result.stdout.trim()
}

fun generateRandomString(length: Int = 12): String {
    val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    return (1..length).map { chars.random() }.joinToString("")
}

fun generateTestId(length: Int = 5) = generateRandomString(length)
