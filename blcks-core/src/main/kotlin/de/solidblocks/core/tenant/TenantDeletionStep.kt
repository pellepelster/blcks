package de.solidblocks.core.tenant

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId

/**
 * What a step of the tenant delete is given to find the tenant's data: the id its rows hang off,
 * and the resource id and name that systems outside the database key their data by.
 *
 * All three, because a step reaches only one of the two sides. A family of entities has rows and
 * uses [id]; a system outside the database has no rows to read the other keys from.
 */
data class TenantDeletionTarget(
    val id: TenantId,
    val resourceId: TenantResourceId,
    val name: TenantName,
)

/**
 * One step of the tenant delete: either a family of tenant-owned entities, for example the
 * deployments or the environments, or a system that stores tenant data outside the database, for
 * example keycloak. The tenant's destroy job asks each step to start, in [stage] order, and asks
 * again on every run until [isDeleted] answers true.
 *
 * A family of entities records the delete request on the entities of the tenant that have none and
 * hands each of them to its own destroy job, the way a tenant asking for one entity does. It waits
 * for nothing itself: the entity destroy jobs do the work, and the stage order keeps the delete
 * order (see "delete order" in doc/GLOSSARY.md). A system outside the database removes its data in
 * the run and answers [isDeleted] once nothing of the tenant is left in it.
 *
 * Every method is called with admin permissions by the destroy job, and both are idempotent: a run
 * that finds nothing left to ask for writes nothing, and the job repeats until the step is done.
 * A step that cannot finish is not an error and throws nothing; it holds the delete where it is
 * until it can, and the steps after it wait.
 */
interface TenantDeletionStep {
    /** What this step is called in a log line, for example "deployments" or "keycloak". */
    val what: String

    /**
     * The place of this step in the delete order, leaves first. A step is asked to start only
     * after every step with a lower stage answers [isDeleted]. Two steps never share a stage.
     */
    val stage: Int

    /**
     * Removes what this step holds for [tenant], or asks for its removal, and answers how much it
     * acted on. Zero means there was nothing left to ask for, not that the step is done;
     * [isDeleted] is what says that.
     *
     * A refusal is not an error: whatever something still holds back is left for the next run of
     * the destroy job.
     */
    fun requestDeletion(tenant: TenantDeletionTarget): Int

    /** Whether nothing of [tenant] is left in this step, so the next step may start. */
    fun isDeleted(tenant: TenantDeletionTarget): Boolean
}

/**
 * The delete order of the steps, leaves first, in one place so that no two of them share a stage
 * and the order can be read without opening seven files. The numbers are spaced, so a step added
 * later fits between two without moving the rest.
 *
 * The entity families come first, in the order the entity repositories refuse in: a deployment
 * goes before its service and its server, and a server before its environment. The domains follow
 * the services, which is where their assignments go.
 *
 * The systems outside the database come last, because they are keyed by the tenant rather than by
 * an entity and their data outlives every row above them. They are still ahead of the wipe, which
 * needs the rows to find them again if it has to be retried.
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
    const val KEYCLOAK = 60
    const val TENANT_STORAGE = 70
}
