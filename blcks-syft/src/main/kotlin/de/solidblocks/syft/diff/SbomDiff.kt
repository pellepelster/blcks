package de.solidblocks.syft.diff

import de.solidblocks.syft.Sbom

/**
 * A package that both snapshots hold, with a different version.
 *
 * [previous] and [current] are the same package: they have the same [SbomPackage.identity]. Read
 * [previousVersion] and [currentVersion] to get the two versions.
 */
data class SbomPackageChange(
    /** The package as the older snapshot holds it. */
    val previous: SbomPackage,
    /** The package as the newer snapshot holds it. */
    val current: SbomPackage,
) {
    /** What makes the two the same package. */
    val identity: SbomPackageIdentity get() = current.identity

    /** The name of the package in the newer snapshot. */
    val name: String get() = current.name

    /** The version of the older snapshot, or `null` where it wrote none. */
    val previousVersion: String? get() = previous.version

    /** The version of the newer snapshot, or `null` where it wrote none. */
    val currentVersion: String? get() = current.version
}

/**
 * What changed between two SBOM snapshots.
 *
 * ```
 * val diff = SbomDiff.between(SbomParser.parse(older), SbomParser.parse(newer))
 * diff.added.forEach { log.info { "added ${it.name} ${it.version}" } }
 * diff.changed.forEach { log.info { "${it.name} ${it.previousVersion} -> ${it.currentVersion}" } }
 * ```
 *
 * [previous] and [current] name the two snapshots that were compared, and hold the two dates that
 * the producers wrote. The two snapshots are permitted to be of different formats, because a
 * snapshot holds normalized packages.
 *
 * The three lists are sorted by the package identity, thus two runs over the same input give the
 * same output.
 */
data class SbomDiff(
    /** The older snapshot. */
    val previous: SbomSnapshotInfo,
    /** The newer snapshot. */
    val current: SbomSnapshotInfo,
    /** The packages that only the newer snapshot holds. */
    val added: List<SbomPackage>,
    /** The packages that only the older snapshot holds. */
    val removed: List<SbomPackage>,
    /** The packages that both snapshots hold, with a different version. */
    val changed: List<SbomPackageChange>,
    /** How many packages both snapshots hold with the same versions. */
    val unchanged: Int,
) {
    /** True if nothing was added, removed or changed. */
    val isEmpty: Boolean get() = added.isEmpty() && removed.isEmpty() && changed.isEmpty()

    companion object {
        /** Compares two parsed documents. [previous] is the older one. */
        fun between(
            previous: Sbom,
            current: Sbom,
        ) = between(SbomSnapshot.of(previous), SbomSnapshot.of(current))

        /**
         * Compares two snapshots. [previous] is the older one.
         *
         * A package is the same package in both snapshots when it has the same
         * [SbomPackageIdentity]. It is added where only [current] holds the identity, removed where
         * only [previous] holds it, and changed where both hold it with a different version.
         *
         * One identity holds more than one package only where two builds of it share the identity,
         * for example the same library for two architectures. Where the two snapshots then do not
         * have the same number of versions, the versions that cannot be paired go to [added] and
         * [removed], because there is no way to tell which build became which.
         */
        fun between(
            previous: SbomSnapshot,
            current: SbomSnapshot,
        ): SbomDiff {
            val before = previous.packagesByIdentity
            val after = current.packagesByIdentity

            val added =
                after
                    .filterKeys { it !in before }
                    .values
                    .flatten()
                    .toMutableList()
            val removed =
                before
                    .filterKeys { it !in after }
                    .values
                    .flatten()
                    .toMutableList()
            val changed = mutableListOf<SbomPackageChange>()
            var unchanged = 0

            before.keys.intersect(after.keys).forEach { identity ->
                val gone = before.getValue(identity).filterNot { it.version in versionsOf(after.getValue(identity)) }
                val fresh = after.getValue(identity).filterNot { it.version in versionsOf(before.getValue(identity)) }

                when {
                    gone.isEmpty() && fresh.isEmpty() -> unchanged++
                    gone.size == 1 && fresh.size == 1 -> changed += SbomPackageChange(gone.single(), fresh.single())
                    else -> {
                        removed += gone
                        added += fresh
                    }
                }
            }

            return SbomDiff(
                previous = previous.info,
                current = current.info,
                added = added.sortedBy { it.identity },
                removed = removed.sortedBy { it.identity },
                changed = changed.sortedBy { it.identity },
                unchanged = unchanged,
            )
        }

        private fun versionsOf(packages: List<SbomPackage>) = packages.mapTo(mutableSetOf()) { it.version }
    }
}
