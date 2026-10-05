package de.solidblocks.examples.javaspringwuphf;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class VisitCounterController {

    private final VisitCounter visits;
    private final ProcessEnvironment environment;

    public VisitCounterController(VisitCounter visits, ProcessEnvironment environment) {
        this.visits = visits;
        this.environment = environment;
    }

    @GetMapping("/")
    public ResponseEntity<Object> visit(
            @RequestHeader(value = HttpHeaders.ACCEPT, required = false) String accept) {
        VisitReport report =
                new VisitReport(visits.recordVisit(), visits.storage(), environment.report());

        if (wantsJson(accept)) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(report);
        }

        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .body(WuphfPage.render(report));
    }

    private static boolean wantsJson(String accept) {
        if (accept == null || accept.isBlank()) {
            return false;
        }

        List<MediaType> accepted;
        try {
            accepted = MediaType.parseMediaTypes(accept);
        } catch (InvalidMediaTypeException e) {
            return false;
        }

        return accepted.stream()
                .filter(type -> !type.isWildcardType() && !type.isWildcardSubtype())
                .anyMatch(MediaType.APPLICATION_JSON::equalsTypeAndSubtype);
    }
}
