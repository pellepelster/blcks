package de.solidblocks.cloud.ansible.roles

import java.security.MessageDigest

/**
 * What a machine says about the roles that were applied to it.
 *
 * Ansible-playbook has no plan mode, so nothing can ask a machine what a role would change. What
 * it can be asked is what was applied to it last: every run writes one marker per role, holding a
 * fingerprint of the role and its inputs, and a later diff reads them back and compares. A machine
 * that was deleted and created again carries no markers however cleanly the roles ran on the one
 * before it, which is the case no record kept beside the machine can answer.
 *
 * The markers are written by the `blcks.cloud.role_markers` role as the last role of the run, so a
 * run that failed anywhere leaves the markers of the run before it - which no longer match, or are
 * not there at all.
 *
 * They live under one [dir] per scope: several deployments can apply roles to one machine, and two
 * of them applying `blcks.cloud.common` with different inputs must not overwrite each other's word.
 */
object RoleMarkers {
    /**
     * Where the markers of every scope live: state a program maintains, which the FHS puts under
     * `/var/lib/<subsystem>` rather than in `/etc`, where an operator's configuration lives. It is
     * on the machine's local disk, so it goes with the machine - which is what a marker is for.
     *
     * World readable: the diff reads the markers as the login account, which is not root on every
     * image.
     */
    const val DIR = "/var/lib/blcks/roles"

    /**
     * A scope is one path segment and nothing else - it is interpolated into a shell command below,
     * and `..` would name the directory the scopes live in rather than a scope.
     */
    private const val MAX_SCOPE_LENGTH = 64

    private val SCOPE = Regex("[A-Za-z0-9._-]{1,$MAX_SCOPE_LENGTH}")

    /**
     * [raw] as a scope. Whatever a path segment and a shell word cannot carry becomes a dash: a
     * scope is derived from an id or a resource name, and neither is worth failing a run over.
     */
    fun scopeOf(raw: String): String =
        raw
            .replace(Regex("[^A-Za-z0-9._-]"), "-")
            .take(MAX_SCOPE_LENGTH)
            .let { if (it.any { char -> char != '.' }) it else "default" }

    fun dir(scope: String): String {
        require(SCOPE.matches(scope) && scope.any { it != '.' }) { "'$scope' is not a marker scope" }
        return "$DIR/$scope"
    }

    /**
     * The fingerprints a run of [roles] leaves behind, by role name. A role applied more than once
     * in one run has one marker over all of its occurrences, in the order they are applied: the
     * marker is named after the role, and two files of one name are one file.
     */
    fun of(roles: List<TypedRole>): Map<String, String> =
        roles
            .groupBy { it.name }
            .mapValues { (_, occurrences) -> fingerprint(occurrences) }

    /**
     * Reads every marker of [scope] as `<role name> <fingerprint>` lines. A scope with no directory
     * yet - a machine these roles never ran on - prints nothing and exits cleanly, which is a
     * machine that answered rather than one that could not be asked.
     */
    fun readCommand(scope: String) = "for f in ${dir(scope)}/*; do [ -f \"\$f\" ] && echo \"\${f##*/} \$(cat \"\$f\")\"; done; exit 0"

    fun parse(output: String): Map<String, String> =
        output
            .lineSequence()
            .mapNotNull { line ->
                val name = line.substringBefore(' ', "").trim()
                val fingerprint = line.substringAfter(' ', "").trim()
                if (name.isEmpty() || fingerprint.isEmpty()) null else name to fingerprint
            }.toMap()

    /**
     * What a role and its inputs come to. The vars are what a role is told to do, so a changed
     * password or a changed port is a changed fingerprint and the roles are applied again - all
     * but the ones the role calls volatile, which are new on every read and would make a
     * fingerprint that never matches twice.
     *
     * Staged files are named but not read: their bytes are an artifact in the blob storage, which
     * would have to be fetched on every diff to hash, and an artifact only ever changes with the
     * service configuration version - which is a new deployment, with a scope of its own and no
     * markers in it.
     */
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
