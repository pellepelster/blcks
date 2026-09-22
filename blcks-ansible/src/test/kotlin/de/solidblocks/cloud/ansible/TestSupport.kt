package de.solidblocks.cloud.ansible

import de.solidblocks.cloud.ansible.roles.JavaServiceRole
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import de.solidblocks.cloud.ansible.roles.TypedRole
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
                // Only the key given here. An ssh agent on the developer machine offers its own
                // keys first, and the vm stops the login on MaxAuthTries before this key is sent.
                "-o",
                "IdentitiesOnly=yes",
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

/**
 * The same role, told the instance must be absent - applied as a role of its own, the way a test
 * of one instance beside another needs it. What [Ansible.removeRoles] runs for a removal.
 */
fun PostgresStandaloneRole.undeployed(): TypedRole =
    object : TypedRole {
        override val name = this@undeployed.name
        override val vars = this@undeployed.removalVars
    }

/**
 * The same service, told it must be absent - applied as a role of its own, the way a test that
 * undeploys one service beside another needs it. What [Ansible.removeRoles] runs for a removal.
 */
fun JavaServiceRole.undeployed(): TypedRole =
    object : TypedRole {
        override val name = this@undeployed.name
        override val vars = this@undeployed.removalVars
    }

fun generateRandomString(length: Int = 12): String {
    val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    return (1..length).map { chars.random() }.joinToString("")
}

fun generateTestId(length: Int = 5) = generateRandomString(length)
