package de.solidblocks.cloud.model.extension

/**
 * A bean [ModelTestbed.cleanAllTables] calls before it empties the schema, for a context with
 * something of its own running against the database.
 *
 * The wipe is not the only writer: a controller context keeps a Quartz scheduler that writes for
 * every entity the database holds. Emptying the schema under it left rows the wipe had passed and,
 * because the wipe is one transaction, rolled the whole thing back. Stopping the writers first
 * breaks that cycle, so this runs on every wipe.
 *
 * An implementation has to be idempotent and return only once the writing stopped. A context with
 * nothing of the kind declares no bean.
 */
fun interface BeforeSchemaCleanup {
    fun beforeSchemaCleanup()
}
