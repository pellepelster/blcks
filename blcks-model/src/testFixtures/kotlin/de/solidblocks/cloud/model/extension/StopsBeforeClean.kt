package de.solidblocks.cloud.model.extension

/**
 * Something that writes to the database on its own schedule, stopped before the testbed empties it.
 *
 * Without this the clean races whatever is running: a write between two of its statements leaves a
 * row pointing at a removed parent, and the delete fails on a foreign key in whichever test happens
 * to be running. The testbed calls every such bean in the context, so a module that runs background
 * work declares one.
 */
fun interface StopsBeforeClean {
    fun stopBeforeClean()
}
