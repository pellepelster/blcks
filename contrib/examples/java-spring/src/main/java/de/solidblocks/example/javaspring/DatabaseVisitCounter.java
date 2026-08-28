package de.solidblocks.example.javaspring;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The count kept in the linked postgres database: one row per visit in the table liquibase
 * created, so the total survives a restart and is shared by every instance connected to it.
 */
@Component
@Profile(ExampleApplication.DATABASE_PROFILE)
public class DatabaseVisitCounter implements VisitCounter {

    private final JdbcTemplate jdbc;

    public DatabaseVisitCounter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public long recordVisit() {
        jdbc.update("INSERT INTO visits (visited_at) VALUES (?)", Timestamp.from(Instant.now()));
        Long visits = jdbc.queryForObject("SELECT count(*) FROM visits", Long.class);
        return visits == null ? 0 : visits;
    }
}
