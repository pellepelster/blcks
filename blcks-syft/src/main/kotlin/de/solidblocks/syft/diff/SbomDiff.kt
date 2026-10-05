package de.solidblocks.syft.diff

import de.solidblocks.syft.Sbom

data class SbomPackageChange(
    val previous: SbomPackage,
    val current: SbomPackage,
) {
    val identity: SbomPackageIdentity get() = current.identity

    val name: String get() = current.name

    val previousVersion: String? get() = previous.version

    val currentVersion: String? get() = current.version
}

data class SbomDiff(
    val previous: SbomSnapshotInfo,
    val current: SbomSnapshotInfo,
    val added: List<SbomPackage>,
    val removed: List<SbomPackage>,
    val changed: List<SbomPackageChange>,
    val unchanged: Int,
) {
    val isEmpty: Boolean get() = added.isEmpty() && removed.isEmpty() && changed.isEmpty()

    companion object {
        fun between(
            previous: Sbom,
            current: Sbom,
        ) = between(SbomSnapshot.of(previous), SbomSnapshot.of(current))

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
