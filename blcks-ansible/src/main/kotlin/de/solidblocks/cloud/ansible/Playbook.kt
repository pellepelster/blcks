package de.solidblocks.cloud.ansible

class Playbook(
    val plays: List<Play>,
) {
    fun render(): String =
        buildString {
            appendLine("---")
            plays.forEach { append(it.render()) }
        }
}

class Play(
    val hosts: String,
    val become: Boolean,
    val vars: Map<String, String>,
    val roles: List<Role>,
    /**
     * Whether ansible reads the machine's facts before the roles run. Gathering is a round trip
     * and most of the cost of a short run, so a play whose roles all say they need no facts skips
     * it - see [de.solidblocks.cloud.ansible.roles.TypedRole.gathersFacts].
     */
    val gatherFacts: Boolean = true,
) {
    fun render(): String =
        buildString {
            appendLine("- hosts: $hosts")
            if (become) appendLine("  become: true")
            if (!gatherFacts) appendLine("  gather_facts: false")
            if (vars.isNotEmpty()) {
                appendLine("  vars:")
                vars.forEach { (key, value) -> appendLine("    $key: ${yamlScalar(value)}") }
            }
            if (roles.isNotEmpty()) {
                appendLine("  roles:")
                roles.forEach { append(it.render()) }
            }
        }
}

class Role(
    val name: String,
    val vars: Map<String, String>,
) {
    fun render(): String =
        buildString {
            appendLine("    - role: $name")
            vars.forEach { (key, value) -> appendLine("      $key: ${yamlScalar(value)}") }
        }
}

// Render a string as a double-quoted YAML scalar so values containing YAML-
// significant characters (e.g. the leading '*' in pgBackRest OnCalendar
// expressions, or ':') don't break the document. Newlines must be escaped:
// raw line breaks inside a double-quoted scalar are folded to spaces, which
// would corrupt multi-line values like PEM certificates.
private fun yamlScalar(value: String): String =
    "\"" +
        value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t") +
        "\""

@AnsibleDsl
class PlayBuilder(
    private val hosts: String,
) {
    var become: Boolean = false

    var gatherFacts: Boolean = true

    private val playVars = linkedMapOf<String, String>()
    private val roles = mutableListOf<Role>()

    fun vars(block: VarsScope.() -> Unit) {
        playVars.putAll(VarsScope().apply(block).vars)
    }

    fun role(
        name: String,
        block: VarsScope.() -> Unit = {},
    ) {
        roles += Role(name, VarsScope().apply(block).vars)
    }

    fun build(): Play = Play(hosts, become, playVars, roles, gatherFacts)
}

@AnsibleDsl
class PlaybookBuilder {
    private val plays = mutableListOf<Play>()

    fun play(
        hosts: String,
        block: PlayBuilder.() -> Unit,
    ) {
        plays += PlayBuilder(hosts).apply(block).build()
    }

    fun build(): Playbook = Playbook(plays)
}

fun playbook(block: PlaybookBuilder.() -> Unit): Playbook = PlaybookBuilder().apply(block).build()
