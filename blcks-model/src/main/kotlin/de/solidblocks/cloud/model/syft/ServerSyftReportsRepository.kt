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
 * One SBOM a server reported.
 *
 * [report] is the whole document rather than the packages read out of it, because what reads it is
 * a diff between two reports, and a diff needs everything the document said.
 *
 * The column is `jsonb`, which keeps the value and not the bytes: postgres parses the document,
 * orders the keys of an object as it likes and drops the whitespace. What is read back therefore
 * says what was written, and rarely equals it as text. Nothing may depend on the bytes - a
 * signature over the document would need a column of its own.
 */
data class ServerSyftReportEntity(
    val id: UUID,
    val server: ServerId,
    val type: SyftReportType,
    val report: String,
    /**
     * When the scan was made, as the document itself says.
     *
     * This is what reports are ordered by: a machine that reported late still reports what it saw
     * when it looked, and two reports of one machine belong in the order it scanned them.
     */
    val reportCreated: Instant,
    /** When the row was written. */
    val created: Instant,
)

/**
 * The SBOM documents the machines report.
 *
 * A report carries no permissions of its own: it arrives authenticated as the server that made it
 * and is read back through that server, so this stores and lists by server and nothing else.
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
     * A scan writes both formats, so two rows usually share a [ServerSyftReportEntity.reportCreated]
     * and one of them has to be picked. That is the CycloneDX row: both name the same packages,
     * but only CycloneDX says what kind of thing each package is - syft writes an SPDX
     * `primaryPackagePurpose` for almost none of them - so the SPDX row would leave a reader of
     * the packages with an empty column. The rest of the order stands for the case where a machine
     * reported one format and not the other.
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
