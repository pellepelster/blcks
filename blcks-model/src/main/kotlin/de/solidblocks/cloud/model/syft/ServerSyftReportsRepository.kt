package de.solidblocks.cloud.model.syft

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.SERVER_SYFT_REPORTS
import org.jooq.DSLContext
import org.jooq.JSONB
import org.jooq.Record
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** Which of the two SBOM formats a report holds. The name is what the `type` column carries. */
enum class SyftReportType {
    CYCLONEDX,
    SPDX,
    ;

    /** The name in the column, and in the path of the endpoint that takes this format. */
    val wireName: String get() = name.lowercase()

    companion object {
        /** The type of [wireName], or null where no type has that name. */
        fun of(wireName: String): SyftReportType? = entries.firstOrNull { it.wireName == wireName }
    }
}

/**
 * One SBOM a server reported. [report] is the whole document rather than the packages read out of
 * it, because a diff between two reports needs everything the document said.
 *
 * The column is `jsonb`, which keeps the value and not the bytes: postgres parses the document,
 * orders keys as it likes and drops whitespace. What is read back says what was written but rarely
 * equals it as text, so nothing may depend on the bytes.
 */
data class ServerSyftReportEntity(
    val id: UUID,
    val server: ServerId,
    val type: SyftReportType,
    val report: String,
    /**
     * When the scan was made, as the document says. Reports are ordered by this: a server that
     * reported late still reports what it saw when it looked.
     */
    val reportCreated: Instant,
    /** When the row was written. */
    val created: Instant,
)

/**
 * The SBOM documents the servers report. A report carries no permissions of its own: it arrives
 * authenticated as the server that made it, so this stores and lists by server and nothing else.
 */
@Repository
class ServerSyftReportsRepository(
    private val dsl: DSLContext,
) {
    /**
     * @param reportCreated when the scan was made, taken from the document rather than from the
     *   clock of the controller.
     */
    fun create(
        server: ServerId,
        type: SyftReportType,
        report: String,
        reportCreated: Instant,
    ): ServerSyftReportEntity {
        val id = newId()
        val created = modelNow()

        dsl
            .insertInto(SERVER_SYFT_REPORTS)
            .set(SERVER_SYFT_REPORTS.ID, id)
            .set(SERVER_SYFT_REPORTS.SERVER, server.uuid)
            .set(SERVER_SYFT_REPORTS.TYPE, type.wireName)
            .set(SERVER_SYFT_REPORTS.REPORT, JSONB.valueOf(report))
            .set(SERVER_SYFT_REPORTS.REPORT_CREATED, reportCreated.atOffset(ZoneOffset.UTC))
            .set(SERVER_SYFT_REPORTS.CREATED, created)
            .execute()

        return ServerSyftReportEntity(id, server, type, report, reportCreated, created.toInstant())
    }

    /** Everything the server reported, newest scan first - a reader wants the current one. */
    fun list(server: ServerId): List<ServerSyftReportEntity> =
        dsl
            .selectFrom(SERVER_SYFT_REPORTS)
            .where(SERVER_SYFT_REPORTS.SERVER.eq(server.uuid))
            .orderBy(SERVER_SYFT_REPORTS.REPORT_CREATED.desc())
            .fetch()
            .map { it.toServerSyftReportEntity() }

    /** What the server reported in [type], newest first. */
    fun list(
        server: ServerId,
        type: SyftReportType,
    ): List<ServerSyftReportEntity> =
        dsl
            .selectFrom(SERVER_SYFT_REPORTS)
            .where(SERVER_SYFT_REPORTS.SERVER.eq(server.uuid))
            .and(SERVER_SYFT_REPORTS.TYPE.eq(type.wireName))
            .orderBy(SERVER_SYFT_REPORTS.REPORT_CREATED.desc())
            .fetch()
            .map { it.toServerSyftReportEntity() }

    /**
     * The report of the newest scan the server made, or null where it never made one.
     *
     * A scan writes both formats, so two rows usually share a
     * [ServerSyftReportEntity.reportCreated]. The CycloneDX row is picked, because only it says
     * what kind of thing each package is; syft writes an SPDX `primaryPackagePurpose` for almost
     * none. The rest of the order covers a server that reported one format only.
     */
    fun latest(server: ServerId): ServerSyftReportEntity? =
        dsl
            .selectFrom(SERVER_SYFT_REPORTS)
            .where(SERVER_SYFT_REPORTS.SERVER.eq(server.uuid))
            .orderBy(
                SERVER_SYFT_REPORTS.REPORT_CREATED.desc(),
                // true sorts after false in postgres, so descending puts the CycloneDX row first
                SERVER_SYFT_REPORTS.TYPE.eq(SyftReportType.CYCLONEDX.wireName).desc(),
                SERVER_SYFT_REPORTS.CREATED.desc(),
                // a tiebreak, so two rows written in the same instant still order the same way twice
                SERVER_SYFT_REPORTS.ID.desc(),
            ).limit(1)
            .fetchOne()
            ?.toServerSyftReportEntity()

    /** The report the server made last in [type], or null where it never made one. */
    fun latest(
        server: ServerId,
        type: SyftReportType,
    ): ServerSyftReportEntity? =
        dsl
            .selectFrom(SERVER_SYFT_REPORTS)
            .where(SERVER_SYFT_REPORTS.SERVER.eq(server.uuid))
            .and(SERVER_SYFT_REPORTS.TYPE.eq(type.wireName))
            .orderBy(SERVER_SYFT_REPORTS.REPORT_CREATED.desc())
            .limit(1)
            .fetchOne()
            ?.toServerSyftReportEntity()
}

fun Record.toServerSyftReportEntity(): ServerSyftReportEntity {
    val type = get(SERVER_SYFT_REPORTS.TYPE)!!
    return ServerSyftReportEntity(
        id = get(SERVER_SYFT_REPORTS.ID)!!,
        server = ServerId(get(SERVER_SYFT_REPORTS.SERVER)!!),
        type = requireNotNull(SyftReportType.of(type)) { "unknown syft report type '$type'" },
        report = get(SERVER_SYFT_REPORTS.REPORT)!!.data(),
        reportCreated = get(SERVER_SYFT_REPORTS.REPORT_CREATED)!!.withOffsetSameInstant(ZoneOffset.UTC).toInstant(),
        created = get(SERVER_SYFT_REPORTS.CREATED)!!.withOffsetSameInstant(ZoneOffset.UTC).toInstant(),
    )
}
