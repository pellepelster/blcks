package de.solidblocks.examples.javaspringwuphf;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class ExampleApplication {

    static final String DATABASE_PROFILE = "database";
    static final String MEMORY_PROFILE = "memory";

    static final String HOST_VARIABLE = "BLCKS_DATABASE1_HOST";

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(ExampleApplication.class);
        application.setAdditionalProfiles(profile(System.getenv(HOST_VARIABLE)));
        application.run(args);
    }

    static String profile(String host) {
        return host == null || host.isBlank() ? MEMORY_PROFILE : DATABASE_PROFILE;
    }

    @Bean
    ProcessEnvironment processEnvironment() {
        return new ProcessEnvironment(System.getenv());
    }
}
