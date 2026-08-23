package de.solidblocks.base.entities

/**
 * Everything that is stored, and every reference to something stored. What it guarantees is an id
 * and [logText]: how the thing names itself wherever a person reads about it - a log line, an
 * activity log entry, an error message.
 *
 * [logText] is declared and never implemented here, so every entity writes its own and none can be
 * held without being nameable. What it writes is its kind - a word only it knows, and used for
 * nothing else, so it is spelled out there rather than carried around as a field - followed by the
 * best handle it has: its **name** if it has one ([NamedEntity]), otherwise its **resource id**
 * ([ResourceEntity]), and only when nothing is left its **uuid**. So: `service 'website'`.
 *
 * Only leaves implement it. An intermediate type cannot know the kind of the thing it will end up
 * being, and `LogTextTest` renders every implementation as one overview so they can be read side
 * by side - and fails when an entity is added without one.
 */
interface Entity<ID : EntityId> {
    val id: ID

    fun logText(): String
}
