package de.solidblocks.example.javaspring;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class ExampleApplication {

    /** Profile that keeps the visits in postgres, and the one that keeps them in memory. */
    static final String DATABASE_PROFILE = "database";
    static final String MEMORY_PROFILE = "memory";

    /**
     * The environment variable a blcks link to a postgresql-standalone service named {@code
     * database1} sets. Its presence is what decides where the visits are kept: linked, they go to
     * the database; unlinked - running the archive by hand, say - they stay in the process.
     */
    static final String HOST_VARIABLE = "BLCKS_DATABASE1_HOST";

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(ExampleApplication.class);
        application.setAdditionalProfiles(profile(System.getenv(HOST_VARIABLE)));
        application.run(args);
    }

    static String profile(String host) {
        return host == null || host.isBlank() ? MEMORY_PROFILE : DATABASE_PROFILE;
    }
}
