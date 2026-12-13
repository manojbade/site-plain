package com.siteplain.data.loader;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.siteplain.domain.model.Protectiveness;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Reads and checks the five-year review file that the offline pipeline publishes. The file is small
 * (one row per site, about 2,000 at most), so it is read whole. Every check is strict: the pipeline is
 * ours, so any bad row means the pipeline has a bug and the whole file is rejected, never partly loaded.
 * The format is described in docs/plans/five-year-reviews.md, section "The data file".
 */
@Component
public class FiveYearReviewLoader {

    public static final String SOURCE = "Five-year review file";
    public static final int SCHEMA_VERSION = 1;
    static final LocalDate EARLIEST_SIGNED = LocalDate.of(1985, 1, 1);
    private static final int MAX_EXAMPLES = 5;
    private static final Pattern EPA_ID = Pattern.compile("[A-Z]{2}[A-Z0-9]{6,18}");

    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public FiveYearReviewLoader(ObjectMapper objectMapper) {
        this(objectMapper, Clock.systemUTC());
    }

    FiveYearReviewLoader(ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public Parsed parse(Path file) throws IOException {
        JsonNode root;
        try {
            root = objectMapper.readTree(file.toFile());
        } catch (JsonProcessingException e) {
            throw new SourceRejectedException(SOURCE, List.of("not valid JSON: " + e.getOriginalMessage()));
        }
        Problems problems = new Problems();
        List<FiveYearReviewRow> rows = new ArrayList<>();
        if (root == null || !root.isObject()) {
            throw new SourceRejectedException(SOURCE, List.of("file is not a JSON object"));
        }
        JsonNode version = root.path("meta").path("schema_version");
        if (!version.isInt() || version.asInt() != SCHEMA_VERSION) {
            problems.add("meta.schema_version is not " + SCHEMA_VERSION, version.isMissingNode() ? "missing" : version.toString());
        }
        JsonNode data = root.path("data");
        if (!data.isArray()) {
            problems.add("data is not an array", "data");
            return new Parsed(rows, problems.list(), 0);
        }
        LocalDate today = LocalDate.now(clock);
        Set<String> seen = new HashSet<>();
        int index = 0;
        for (JsonNode row : data) {
            index++;
            FiveYearReviewRow parsed = parseRow(row, index, today, seen, problems);
            if (parsed != null) {
                rows.add(parsed);
            }
        }
        JsonNode total = root.path("meta").path("total_data");
        if (total.canConvertToInt() && total.asInt() != index) {
            problems.add("meta.total_data does not match the rows", total.asInt() + " vs " + index);
        }
        return new Parsed(rows, problems.list(), index);
    }

    private FiveYearReviewRow parseRow(JsonNode row, int index, LocalDate today, Set<String> seen, Problems problems) {
        if (!row.isObject()) {
            problems.add("row is not an object", "row " + index);
            return null;
        }
        String epaId = text(row, "epa_id");
        epaId = epaId == null ? null : epaId.toUpperCase(Locale.ROOT);
        String label = epaId != null ? epaId : "row " + index;
        if (epaId == null || !EPA_ID.matcher(epaId).matches()) {
            problems.add("epa_id missing or malformed", label);
            return null;
        }
        if (!seen.add(epaId)) {
            problems.add("duplicate epa_id", epaId);
            return null;
        }
        int before = problems.count();
        LocalDate signed = date(row, "signed_date", label, problems);
        if (row.path("signed_date").isMissingNode() || row.path("signed_date").isNull()) {
            problems.add("signed_date missing", label);
        } else if (signed != null && (signed.isAfter(today) || signed.isBefore(EARLIEST_SIGNED))) {
            problems.add("signed_date out of range", label + " " + signed);
        }
        LocalDate nextDue = date(row, "next_review_due", label, problems);
        if (signed != null && nextDue != null && !nextDue.isAfter(signed)) {
            problems.add("next_review_due is not after signed_date", label);
        }
        Integer reviewNumber = null;
        JsonNode number = row.path("review_number");
        if (!number.isMissingNode() && !number.isNull()) {
            if (number.isInt() && number.asInt() >= 1 && number.asInt() <= 20) {
                reviewNumber = number.asInt();
            } else {
                problems.add("review_number is not a whole number from 1 to 20", label);
            }
        }
        Protectiveness protectiveness = null;
        String code = text(row, "sitewide_protectiveness");
        if (code != null) {
            protectiveness = Protectiveness.fromCode(code).orElse(null);
            if (protectiveness == null) {
                problems.add("unknown sitewide_protectiveness", label + " " + code);
            }
        }
        JsonNode issues = row.path("issues");
        int issueCount = 0;
        int affectingCurrent = 0;
        if (!issues.isMissingNode() && !issues.isNull()) {
            if (!issues.isArray()) {
                problems.add("issues is not an array", label);
            } else {
                for (JsonNode issue : issues) {
                    if (!issue.isObject() || text(issue, "issue") == null) {
                        problems.add("issue without text", label);
                        continue;
                    }
                    issueCount++;
                    if (issue.path("affects_current").asBoolean(false)) {
                        affectingCurrent++;
                    }
                }
            }
        }
        String reportUrl = text(row, "report_url");
        if (!isEpaHttpsUrl(reportUrl)) {
            problems.add("report_url is not an https link on epa.gov", label);
        }
        Boolean flooding = flag(row, "addresses_flooding", label, problems);
        Boolean wildfire = flag(row, "addresses_wildfire", label, problems);
        Boolean pfas = flag(row, "mentions_pfas", label, problems);
        Boolean checked = flag(row, "checked_by_hand", label, problems);
        if (problems.count() != before) {
            return null;
        }
        return new FiveYearReviewRow(epaId, reviewNumber, signed, nextDue, protectiveness, issueCount, affectingCurrent,
                issues.isArray() ? issues.toString() : "[]", flooding, wildfire, pfas, reportUrl, Boolean.TRUE.equals(checked));
    }

    /** The review links go on public pages, so only EPA's own https pages are accepted. */
    static boolean isEpaHttpsUrl(String value) {
        if (value == null) {
            return false;
        }
        try {
            URI uri = new URI(value);
            String host = uri.getHost();
            return "https".equals(uri.getScheme()) && uri.getRawUserInfo() == null && uri.getPort() == -1
                    && host != null && (host.equals("epa.gov") || host.endsWith(".epa.gov"));
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static LocalDate date(JsonNode row, String field, String label, Problems problems) {
        JsonNode value = row.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (value.isTextual()) {
            try {
                return LocalDate.parse(value.asText());
            } catch (DateTimeParseException e) {
                // falls through
            }
        }
        problems.add(field + " is not a YYYY-MM-DD date", label);
        return null;
    }

    private static Boolean flag(JsonNode row, String field, String label, Problems problems) {
        JsonNode value = row.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isBoolean()) {
            problems.add(field + " is not true, false or null", label);
            return null;
        }
        return value.asBoolean();
    }

    private static String text(JsonNode node, String field) {
        JsonNode child = node.path(field);
        if (!child.isTextual()) {
            return null;
        }
        String value = child.asText().trim();
        return value.isEmpty() ? null : value;
    }

    /** Valid rows, every problem found (empty when the file is good), and how many rows the file had. */
    public record Parsed(List<FiveYearReviewRow> rows, List<String> problems, int rowsInFile) {
    }

    /** Groups problems by kind with a few examples each, so one systematic bug gives one readable line. */
    private static final class Problems {
        private final Map<String, List<String>> examples = new LinkedHashMap<>();
        private final Map<String, Integer> counts = new LinkedHashMap<>();
        private int total;

        void add(String kind, String example) {
            total++;
            counts.merge(kind, 1, Integer::sum);
            List<String> list = examples.computeIfAbsent(kind, k -> new ArrayList<>());
            if (list.size() < MAX_EXAMPLES) {
                list.add(example);
            }
        }

        int count() {
            return total;
        }

        List<String> list() {
            List<String> lines = new ArrayList<>();
            counts.forEach((kind, n) -> lines.add(kind + " (" + n + "): " + String.join(", ", examples.get(kind))));
            return lines;
        }
    }
}
