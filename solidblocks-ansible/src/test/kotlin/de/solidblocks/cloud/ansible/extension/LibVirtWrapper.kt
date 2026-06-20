package de.solidblocks.cloud.ansible.extension

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import de.solidblocks.cloud.ansible.expandHome
import java.io.File
import java.nio.file.Path
import java.util.concurrent.TimeUnit

class LibVirtWrapper(
    private val repoRoot: File = Path.of(".").toFile(),
) {
    private val mapper = jacksonObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

    data class LibVirtVm(
        val name: String,
        val ip: String,
        val user: String,
    )

    fun create(
        name: String,
        cpu: Int = 1,
        memory: Int = 1,
        disk: Int = 4,
        sshKey: String = defaultSshKey(),
    ): LibVirtVm {
        val result =
            run(
                "vm",
                "create",
                "--name",
                name,
                "--cpu",
                cpu.toString(),
                "--memory",
                memory.toString(),
                "--disk",
                disk.toString(),
                "--ssh-key",
                sshKey,
                "--json",
                timeout = 300,
            )
        // `mise` prefixes a `[libvirt] $ uv run …` banner, so pick the last line
        // that parses as the create command's JSON object rather than trusting
        // that stdout is clean.
        return result.stdout
            .lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("{") }
            .lastOrNull()
            ?.let { mapper.readValue<LibVirtVm>(it) }
            ?: error("could not parse VM details from create output:\n${result.stdout}")
    }

    /** Reboots [vm] and blocks until it is SSH-reachable again, returning it with its refreshed ip. */
    fun reboot(vm: LibVirtVm): LibVirtVm {
        val result = run("vm", "reboot", vm.name, "--json", timeout = 300)
        val ip =
            result.stdout
                .lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("{") }
                .lastOrNull()
                ?.let { mapper.readTree(it).get("ip")?.asText() }
                ?: error("could not parse VM details from reboot output:\n${result.stdout}")
        return vm.copy(ip = ip)
    }

    /** Destroys a VM by name. A missing domain is tolerated so teardown is idempotent. */
    fun destroy(name: String) {
        val result = run("vm", "destroy", name, timeout = 120, check = false)
        if (result.exitCode != 0 && "no domain named '$name'" !in result.stderr) {
            error("destroying VM '$name' failed (exit ${result.exitCode}):\n${result.stderr}")
        }
    }

    private data class CommandResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
    )

    private fun run(
        vararg args: String,
        timeout: Long,
        check: Boolean = true,
    ): CommandResult {
        val process =
            ProcessBuilder(listOf("mise", "libvirt:run", "--") + args)
                .directory(repoRoot)
                .start()

        val stdout = process.inputStream.bufferedReader().readText()
        val stderr = process.errorStream.bufferedReader().readText()

        if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            error("`mise libvirt -- ${args.joinToString(" ")}` timed out after ${timeout}s")
        }

        val result = CommandResult(process.exitValue(), stdout, stderr)
        if (check && result.exitCode != 0) {
            error(
                "`mise libvirt -- ${args.joinToString(" ")}` failed (exit ${result.exitCode})\n" +
                    "stdout:\n$stdout\nstderr:\n$stderr",
            )
        }
        return result
    }

    companion object {
        private fun defaultSshKey(): String {
            val configured = System.getenv("BLCKS_TEST_SSH_KEY")
            if (!configured.isNullOrBlank()) return expandHome(configured)
            return expandHome("~/.ssh/id_ed25519.pub")
        }
    }
}
