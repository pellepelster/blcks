package de.solidblocks.cloud.model.extension

/**
 * A bean [ModelTestbed.cleanAllTables] calls before it empties the schema, for a context that has
 * something running against the database of its own.
 *
 * The wipe is not the only writer: a controller context keeps a Quartz scheduler that writes for
 * every entity the database still holds, including the ones a previous run left behind - jobs are
 * re-created at boot for everything that exists. Emptying the schema underneath them left rows the
 * wipe had already passed and, because the wipe is one transaction, rolled the whole thing back;
 * the run after that then booted onto a populated database and scheduled jobs for its rows before
 * the first test had started. Stopping the writers first is what breaks that cycle, so this runs
 * on every wipe - before each test and after the last one of a class.
 *
 * Implementations must be idempotent and must return only once the writing has really stopped.
 * A context with nothing of the kind declares no bean and the wipe finds none.
 */
fun interface BeforeSchemaCleanup {
    fun beforeSchemaCleanup()
}
