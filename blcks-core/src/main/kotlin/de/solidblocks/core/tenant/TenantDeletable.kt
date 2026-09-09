package de.solidblocks.core.tenant

import de.solidblocks.base.entities.TenantId

/**
 * One family of tenant-owned entities in the tenant delete, for example the deployments or the
 * environments. The tenant's destroy job asks each family to start its delete, in [stage] order,
 * and asks again on every run until [isDeleted] answers true.
 *
 * An implementation records the delete request on the entities of the tenant that have none and
 * hands each of them to its own destroy job, the way a tenant asking for one entity does. It waits
 * for nothing itself: the entity destroy jobs do the work, and the stage order keeps the delete
 * order (see "delete order" in doc/GLOSSARY.md).
 *
 * Every method is called with admin permissions by the destroy job, and both are idempotent: a run
 * that finds nothing left to ask for writes nothing, and the job repeats until the family is done.
 */
interface TenantDeletable {
    /** What this family is called in a log line, for example "deployments". */
    val what: String

    /**
     * The place of this family in the delete order, leaves first. A family is asked to start only
     * after every family with a lower stage answers [isDeleted]. Two families never share a stage.
     */
    val stage: Int

    /**
     * Records the delete request on the entities of [tenant] that have none, and answers how many
     * it wrote it on. Zero means there was nothing left to ask for, not that the family is done;
     * [isDeleted] is what says that.
     *
     * A refusal is not an error: an entity that something still holds back is left for the next
     * run of the destroy job.
     */
    fun requestDeletion(tenant: TenantId): Int

    /** Whether every entity of this family in [tenant] is deleted, so the next family may start. */
    fun isDeleted(tenant: TenantId): Boolean
}

/**
 * The delete order of the families, leaves first, in one place so that no two of them share a
 * stage and the order can be read without opening six files. The numbers are spaced, so a family
 * added later fits between two without moving the rest.
 *
 * The order is the one the entity repositories refuse in: a deployment goes before its service and
 * its server, and a server before its environment. The domains follow the services, which is where
 * their assignments go.
 *
 * A takeout has no stage of its own. A pending one refuses the undeploy of its deployment, and the
 * deployment stage leaves that deployment for its next run, so the export finishes or the takeout
 * sweep reclaims it and the tenant delete goes on by itself.
 */
object TenantDeletionStages {
    const val DEPLOYMENTS = 10
    const val SERVICES = 20
    const val SERVERS = 30
    const val DOMAINS = 40
    const val ENVIRONMENTS = 50
}
