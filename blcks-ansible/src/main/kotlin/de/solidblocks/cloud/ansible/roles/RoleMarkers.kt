package de.solidblocks.cloud.ansible.roles

import java.security.MessageDigest

object RoleMarkers {
    const val DIR = "/var/lib/blcks/roles"

    private const val MAX_SCOPE_LENGTH = 64

    private val SCOPE = Regex("[A-Za-z0-9._-]{1,$MAX_SCOPE_LENGTH}")

    fun scopeOf(raw: String): String =
        raw
            .replace(Regex("[^A-Za-z0-9._-]"), "-")
            .take(MAX_SCOPE_LENGTH)
            .let { if (it.any { char -> char != '.' }) it else "default" }

    fun dir(scope: String): String {
        require(SCOPE.matches(scope) && scope.any { it != '.' }) { "'$scope' is not a marker scope" }
        return "$DIR/$scope"
    }

    fun of(roles: List<TypedRole>): Map<String, String> =
        roles
            .groupBy { it.name }
            .mapValues { (_, occurrences) -> fingerprint(occurrences) }

    fun of(
        roles: List<TypedRole>,
        content: RoleContent,
    ): Map<String, String> =
        of(roles).mapValues { (role, vars) ->
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(vars.toByteArray())
            digest.update(content.digest(role).toByteArray())
            digest.digest().joinToString("") { "%02x".format(it) }
        }

    fun readCommand(scope: String) = "for f in ${dir(scope)}/*; do [ -f \"\$f\" ] && echo \"\${f##*/} \$(cat \"\$f\")\"; done; exit 0"

    fun parse(output: String): Map<String, String> =
        output
            .lineSequence()
            .mapNotNull { line ->
                val name = line.substringBefore(' ', "").trim()
                val fingerprint = line.substringAfter(' ', "").trim()
                if (name.isEmpty() || fingerprint.isEmpty()) null else name to fingerprint
            }.toMap()

    private fun fingerprint(occurrences: List<TypedRole>): String {
        val digest = MessageDigest.getInstance("SHA-256")

        occurrences.forEach { role ->
            digest.update(role.name.toByteArray())
            role.vars
                .filterKeys { it !in role.volatileVars }
                .toSortedMap()
                .forEach { (key, value) ->
                    digest.update("$key=$value".toByteArray())
                }
            role.files.toSortedMap().forEach { (key, file) ->
                digest.update("$key:${file.filename}".toByteArray())
            }
        }

        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
