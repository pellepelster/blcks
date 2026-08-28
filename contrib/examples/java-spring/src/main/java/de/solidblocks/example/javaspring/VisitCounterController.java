package de.solidblocks.example.javaspring;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.InvalidMimeTypeException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Counts every visit and renders it in the format the caller asked for. Where the count is kept is
 * the {@link VisitCounter}'s business: the linked postgres database when there is one, this
 * process otherwise.
 */
@RestController
public class VisitCounterController {

    private final VisitCounter visits;

    public VisitCounterController(VisitCounter visits) {
        this.visits = visits;
    }

    @GetMapping("/")
    public ResponseEntity<Object> visit(
            @RequestHeader(value = HttpHeaders.ACCEPT, required = false) String accept) {
        long visited = visits.recordVisit();

        if (wantsJson(accept)) {
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("visited", visited));
        }

        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(html(visited));
    }

    /**
     * Only an explicit {@code application/json} counts. A wildcard is what browsers and a plain
     * {@code curl} send when they have no preference, and the page is what those should get, so
     * matching a wildcard here would make html the exception rather than the default.
     */
    private static boolean wantsJson(String accept) {
        if (accept == null || accept.isBlank()) {
            return false;
        }

        List<MediaType> accepted;
        try {
            accepted = MediaType.parseMediaTypes(accept);
        } catch (InvalidMimeTypeException e) {
            return false;
        }

        return accepted.stream()
                .filter(type -> !type.isWildcardType() && !type.isWildcardSubtype())
                .anyMatch(MediaType.APPLICATION_JSON::equalsTypeAndSubtype);
    }

    private static String html(long visited) {
        return """
            <!doctype html>
            <html lang="en">
              <head>
                <meta charset="utf-8" />
                <title>Visits</title>
              </head>
              <body>
                <h1>Visits</h1>
                <p>This service has been visited <strong>%d</strong> time(s).</p>
              </body>
            </html>
            """
                .formatted(visited);
    }
}
