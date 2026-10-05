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

enum class SyftReportType {
    CYCLONEDX,
    SPDX,
    ;

    val wireName: String get() = name.lowercase()

    companion object {
        fun of(wireName: String): SyftReportType? = entries.firstOrNull { it.wireName == wireName }
    }
}

data class ServerSyftReportEntity(
    val id: UUID,
    val server: ServerId,
    val type: SyftReportType,
    val report: String,
    val reportCreated: Instant,
    val created: Instant,
)

@Repository
class ServerSyftReportsRepository(
    private val dsl: DSLContext,
) {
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

    fun list(server: ServerId): List<ServerSyftReportEntity> =
        dsl
            .selectFrom(SERVER_SYFT_REPORTS)
            .where(SERVER_SYFT_REPORTS.SERVER.eq(server.uuid))
            .orderBy(SERVER_SYFT_REPORTS.REPORT_CREATED.desc())
            .fetch()
            .map { it.toServerSyftReportEntity() }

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

    fun latest(server: ServerId): ServerSyftReportEntity? =
        dsl
            .selectFrom(SERVER_SYFT_REPORTS)
            .where(SERVER_SYFT_REPORTS.SERVER.eq(server.uuid))
            .orderBy(
                SERVER_SYFT_REPORTS.REPORT_CREATED.desc(),
                SERVER_SYFT_REPORTS.TYPE.eq(SyftReportType.CYCLONEDX.wireName).desc(),
                SERVER_SYFT_REPORTS.CREATED.desc(),
                SERVER_SYFT_REPORTS.ID.desc(),
            ).limit(1)
            .fetchOne()
            ?.toServerSyftReportEntity()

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
