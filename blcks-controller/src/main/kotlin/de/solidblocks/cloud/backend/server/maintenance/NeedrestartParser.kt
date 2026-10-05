package de.solidblocks.cloud.backend.server.maintenance

enum class KernelState {
    UNKNOWN,
    CURRENT,

    ABI_UPGRADE,

    VERSION_UPGRADE,
    ;

    val rebootRequired: Boolean get() = this == ABI_UPGRADE || this == VERSION_UPGRADE

    companion object {
        fun of(code: String?): KernelState =
            when (code?.trim()) {
                "1" -> CURRENT
                "2" -> ABI_UPGRADE
                "3" -> VERSION_UPGRADE
                else -> UNKNOWN
            }
    }
}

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

data class NeedrestartStatus(
    val version: String?,
    val kernel: NeedrestartKernel?,
    val microcode: NeedrestartMicrocode?,
    val services: List<String>,
    val containers: List<String>,
    val sessions: List<String>,
) {
    val rebootRequired: Boolean get() = kernel?.state?.rebootRequired == true
}

class NeedrestartParseException(
    message: String,
) : RuntimeException(message)

object NeedrestartParser {
    private const val PREFIX = "NEEDRESTART-"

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
