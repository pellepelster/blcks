package de.solidblocks.examples.javaspringwuphf;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class ProcessEnvironment {

    static final String LINK_PREFIX = "BLCKS_";

    private static final Comparator<EnvironmentVariable> BY_NAME =
            Comparator.comparing(EnvironmentVariable::name, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(EnvironmentVariable::name);

    private final EnvironmentReport report;

    public ProcessEnvironment(Map<String, String> environment) {
        this.report = report(environment);
    }

    public EnvironmentReport report() {
        return report;
    }

    private static EnvironmentReport report(Map<String, String> environment) {
        List<EnvironmentVariable> link = new ArrayList<>();
        List<EnvironmentVariable> other = new ArrayList<>();

        environment.forEach(
                (name, value) -> {
                    EnvironmentVariable variable =
                            new EnvironmentVariable(
                                    name,
                                    Secrets.maskIfSecret(name, value),
                                    Secrets.isSecretName(name));
                    (name.startsWith(LINK_PREFIX) ? link : other).add(variable);
                });

        link.sort(BY_NAME);
        other.sort(BY_NAME);
        return new EnvironmentReport(List.copyOf(link), List.copyOf(other));
    }
}
