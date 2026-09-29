package de.solidblocks.cloud.backend.server.maintenance

/** Whether the running kernel is the one the server boots next, from `NEEDRESTART-KSTA`. */
enum class KernelState {
    UNKNOWN,
    CURRENT,

    /** A kernel with the same ABI is installed; the running one is outdated. */
    ABI_UPGRADE,

    /** A kernel of another version is installed. */
    VERSION_UPGRADE,
    ;

    /** Whether only a reboot puts the installed kernel in use. */
    val rebootRequired: Boolean get() = this == ABI_UPGRADE || this == VERSION_UPGRADE

    companion object {
        /** The state needrestart reports as [code]; a code it does not document is [UNKNOWN]. */
        fun of(code: String?): KernelState =
            when (code?.trim()) {
                "1" -> CURRENT
                "2" -> ABI_UPGRADE
                "3" -> VERSION_UPGRADE
                else -> UNKNOWN
            }
    }
}

/** Whether the loaded CPU microcode is the installed one, from `NEEDRESTART-UCSTA`. */
enum class MicrocodeState {
    UNKNOWN,
    CURRENT,
    OBSOLETE,
    ;

    companion object {
        fun of(code: String?): MicrocodeState =
            when (code?.trim()) {
                "1" -> CURRENT
                "2" -> OBSOLETE
                else -> UNKNOWN
            }
    }
}

/** The running ([current]) and the installed ([expected]) kernel release, e.g. `6.1.0-21-amd64`. */
data class NeedrestartKernel(
    val current: String?,
    val expected: String?,
    val state: KernelState,
)

data class NeedrestartMicrocode(
    val current: String?,
    val expected: String?,
    val state: MicrocodeState,
)

/**
 * What `needrestart -b` reports for a server. [kernel] and [microcode] are null where the output
 * holds none of their keys, e.g. in a container, where needrestart does not check the kernel.
 */
data class NeedrestartStatus(
    val version: String?,
    val kernel: NeedrestartKernel?,
    val microcode: NeedrestartMicrocode?,
    /** The systemd units that still run code an update replaced. */
    val services: List<String>,
    val containers: List<String>,
    val sessions: List<String>,
) {
    /**
     * Whether the server has to reboot to run what it has installed. Only the kernel counts for
     * now; outdated microcode is reported in [microcode] but requires no reboot here.
     */
    val rebootRequired: Boolean get() = kernel?.state?.rebootRequired == true
}

class NeedrestartParseException(
    message: String,
) : RuntimeException(message)

/**
 * Reads the batch output of `needrestart -b`: one `NEEDRESTART-<KEY>: <value>` line per value,
 * with the list keys (`SVC`, `CONT`, `SESS`) repeated once per entry.
 */
object NeedrestartParser {
    private const val PREFIX = "NEEDRESTART-"

    /**
     * Keys it does not know and lines of another form are ignored, because needrestart adds keys
     * between versions.
     *
     * @throws NeedrestartParseException where [output] holds no `NEEDRESTART-` line at all, which is
     *   not the output of needrestart.
     */
    fun parse(output: String): NeedrestartStatus {
        val values =
            output
                .lineSequence()
                .map { it.trim() }
                .filter { it.startsWith(PREFIX) }
                .mapNotNull { line ->
                    val separator = line.indexOf(':')
                    if (separator < 0) {
                        null
                    } else {
                        line.substring(PREFIX.length, separator).trim() to line.substring(separator + 1).trim()
                    }
                }.toList()

        if (values.isEmpty()) {
            throw NeedrestartParseException("no '$PREFIX' line in the output of needrestart")
        }

        fun single(key: String) = values.lastOrNull { it.first == key }?.second?.ifBlank { null }

        fun all(key: String) = values.filter { it.first == key }.map { it.second }.filter { it.isNotBlank() }

        fun hasAny(vararg keys: String) = values.any { it.first in keys }

        val kernel =
            if (hasAny("KCUR", "KEXP", "KSTA")) {
                NeedrestartKernel(single("KCUR"), single("KEXP"), KernelState.of(single("KSTA")))
            } else {
                null
            }

        val microcode =
            if (hasAny("UCCUR", "UCEXP", "UCSTA")) {
                NeedrestartMicrocode(single("UCCUR"), single("UCEXP"), MicrocodeState.of(single("UCSTA")))
            } else {
                null
            }

        return NeedrestartStatus(
            version = single("VER"),
            kernel = kernel,
            microcode = microcode,
            services = all("SVC"),
            containers = all("CONT"),
            sessions = all("SESS"),
        )
    }
}
