package de.solidblocks.base.entities

/**
 * Everything that is stored, and every reference to something stored. It guarantees an id and
 * [logText]: how the thing names itself wherever a person reads about it.
 *
 * [logText] is declared and never implemented here, so every entity writes its own. It writes its
 * kind, a word only it knows, then the best handle it has: its name ([NamedEntity]), else its
 * resource id ([ResourceEntity]), else its uuid. So: `service 'website'`.
 *
 * Only leaves implement it, because an intermediate type cannot know the kind it will be.
 * `LogTextTest` renders every implementation as one overview and fails on a missing one.
 */
interface Entity<ID : EntityId> {
    val id: ID

    fun logText(): String
}
