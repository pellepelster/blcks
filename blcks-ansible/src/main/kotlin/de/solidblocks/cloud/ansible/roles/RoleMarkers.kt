package de.solidblocks.cloud.ansible.roles

import java.security.MessageDigest

/**
 * What a machine says about the roles that were applied to it.
 *
 * ansible-playbook has no plan mode, so a machine cannot be asked what a role would change. It can
 * be asked what was applied last: every run writes one marker per role holding a fingerprint of the
 * role, its inputs and its own files (see [RoleContent]), and a later diff compares. A machine that
 * was deleted and created again carries no markers, which no record kept beside the machine can
 * answer.
 *
 * The `blcks.cloud.role_markers` role writes them as the last role of the run, so a run that failed
 * anywhere leaves the markers of the run before it.
 *
 * They live under one [dir] per scope, so two deployments applying `blcks.cloud.common` with
 * different inputs cannot overwrite each other.
 */
object RoleMarkers {
    /**
     * Where the markers of every scope live. The FHS puts state a program maintains under
     * `/var/lib/<subsystem>`, not in `/etc`. On the machine's local disk, so it goes with the
     * machine, which is what a marker is for.
     *
     * World readable, because the diff reads the markers as the login account.
     */
    const val DIR = "/var/lib/blcks/roles"

    /**
     * A scope is one path segment: it is interpolated into a shell command below, where `..` would
     * name the directory the scopes live in.
     */
    private const val MAX_SCOPE_LENGTH = 64

    private val SCOPE = Regex("[A-Za-z0-9._-]{1,$MAX_SCOPE_LENGTH}")

    /**
     * [raw] as a scope. What a path segment and a shell word cannot carry becomes a dash, because a
     * scope comes from an id or a resource name and is not worth failing a run over.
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
     * What [roles] were told, by role name. A role applied more than once has one marker over all
     * its occurrences, in the order they are applied, because the marker is named after the role.
     *
     * Half of a marker: what a run writes and a diff compares is [of] with a [RoleContent], which
     * also answers for the role's own files.
     */
    fun of(roles: List<TypedRole>): Map<String, String> =
        roles
            .groupBy { it.name }
            .mapValues { (_, occurrences) -> fingerprint(occurrences) }

    /**
     * The fingerprints of [roles] as [of] takes them, each one taken together with what the role
     * itself holds in [content].
     *
     * This is the form a run writes and a diff compares: a role is applied again both when it is
     * told something else and when the role's own files changed. [of] alone answers only the first,
     * and the roles travel inside the application jar - so a release that changed nothing but a
     * role's tasks would leave every machine on the roles of the release before it.
     */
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

    /**
     * Reads every marker of [scope] as `<role name> <fingerprint>` lines. A scope with no directory
     * yet prints nothing and exits cleanly, which is a machine that answered with nothing.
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
     * What a role and its inputs come to. A changed password or port is a changed fingerprint, so
     * the roles are applied again - except for the vars the role calls volatile, which are new on
     * every read and would never match twice.
     *
     * Staged files are named but not read: hashing them means fetching the artifact on every diff,
     * and an artifact only changes with the configuration version, which is a new deployment with
     * a scope of its own.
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
