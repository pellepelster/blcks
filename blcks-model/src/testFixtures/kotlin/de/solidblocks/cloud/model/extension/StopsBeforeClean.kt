package de.solidblocks.cloud.model.extension

/**
 * Something that writes to the database on its own schedule, brought to a stop before the testbed
 * empties it.
 *
 * Without this the clean races whatever is still running: a write that lands between two of its
 * statements leaves a row pointing at a parent already removed, and the delete fails on a foreign
 * key - in whichever test happened to be running, which is not the one at fault. The testbed calls
 * every such bean it finds in the context, so a module that runs background work declares one and
 * no test has to remember to.
 */
fun interface StopsBeforeClean {
    fun stopBeforeClean()
}
