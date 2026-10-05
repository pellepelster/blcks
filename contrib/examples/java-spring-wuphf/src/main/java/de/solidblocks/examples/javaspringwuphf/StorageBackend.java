package de.solidblocks.examples.javaspringwuphf;

import java.util.Map;

public record StorageBackend(
        String kind,
        String name,
        String description,
        boolean persistent,
        boolean shared,
        Map<String, String> details) {}
