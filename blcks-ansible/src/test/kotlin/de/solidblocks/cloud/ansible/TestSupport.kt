package de.solidblocks.cloud.ansible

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
 * The same role, told the instance must be absent.
 *
 * The var is set here rather than on [PostgresStandaloneRole], because the caller that will ask
 * for an undeploy - the deployment's reconcile toward absent of ADR 0001 - is not built yet. What
 * the role does with the var is what the tests using this are about.
 */
fun PostgresStandaloneRole.undeployed(): TypedRole =
    object : TypedRole {
        override val name = this@undeployed.name
        override val vars = this@undeployed.vars + ("postgres_standalone_undeploy" to "true")
    }

fun generateRandomString(length: Int = 12): String {
    val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    return (1..length).map { chars.random() }.joinToString("")
}

fun generateTestId(length: Int = 5) = generateRandomString(length)
