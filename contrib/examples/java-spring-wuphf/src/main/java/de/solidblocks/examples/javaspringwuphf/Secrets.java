package de.solidblocks.examples.javaspringwuphf;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class Secrets {

    static final String MASK = "********";

    private static final List<String> SECRET_PARTS =
            List.of(
                    "PASSWORD",
                    "PASSWD",
                    "SECRET",
                    "TOKEN",
                    "KEY",
                    "CREDENTIAL",
                    "PRIVATE",
                    "AUTH",
                    "SIGNATURE",
                    "SALT",
                    "CERT");

    private static final Pattern USER_INFO = Pattern.compile("(//[^/@\\s]*:)[^/@\\s]*@");

    private static final Pattern SECRET_PARAMETER =
            Pattern.compile(
                    "([?&][^=&\\s]*(?:password|passwd|secret|token|key|credential)[^=&\\s]*=)[^&\\s]*",
                    Pattern.CASE_INSENSITIVE);

    static boolean isSecretName(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }

        String upper = name.toUpperCase(Locale.ROOT);
        return SECRET_PARTS.stream().anyMatch(upper::contains);
    }

    static String maskIfSecret(String name, String value) {
        if (isSecretName(name)) {
            return MASK;
        }

        return value == null ? "" : value;
    }

    static String maskUrl(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }

        String withoutUserInfo = USER_INFO.matcher(url).replaceAll("$1" + MASK + "@");
        return SECRET_PARAMETER.matcher(withoutUserInfo).replaceAll("$1" + MASK);
    }

    private Secrets() {}
}
