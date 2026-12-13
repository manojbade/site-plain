package com.siteplain.data.loader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.siteplain.domain.model.Protectiveness;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FiveYearReviewLoaderTest {

    private static final Clock DEC_2026 = Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneOffset.UTC);

    private final FiveYearReviewLoader loader = new FiveYearReviewLoader(new ObjectMapper(), DEC_2026);

    @TempDir
    Path dir;

    @Test
    void goodFile_parsesEveryRowWithIssueCounts() throws IOException {
        FiveYearReviewLoader.Parsed parsed = loader.parse(write("""
                {"meta":{"schema_version":1,"generated_at":"2026-12-01T00:00:00Z","total_data":2},
                 "data":[
                  {"epa_id":"gad000000001","review_number":4,"signed_date":"2024-09-20","next_review_due":"2029-09-20",
                   "sitewide_protectiveness":"SHORT_TERM_PROTECTIVE",
                   "issues":[{"issue":"Institutional controls not in place","recommendation":"Record the deed notice",
                              "affects_current":false,"affects_future":true},
                             {"issue":"Vapor intrusion not evaluated","affects_current":true,"affects_future":true}],
                   "addresses_flooding":false,"addresses_wildfire":null,"mentions_pfas":true,
                   "report_url":"https://semspub.epa.gov/src/document/04/100000001","checked_by_hand":true},
                  {"epa_id":"GAD000000002","signed_date":"2021-03-01","sitewide_protectiveness":null,
                   "report_url":"https://www.epa.gov/superfund/fixture-2"}
                 ]}
                """));

        assertThat(parsed.problems()).isEmpty();
        assertThat(parsed.rowsInFile()).isEqualTo(2);
        FiveYearReviewRow first = parsed.rows().get(0);
        assertThat(first.epaId()).isEqualTo("GAD000000001");
        assertThat(first.reviewNumber()).isEqualTo(4);
        assertThat(first.signedDate()).isEqualTo(LocalDate.of(2024, 9, 20));
        assertThat(first.protectiveness()).isEqualTo(Protectiveness.SHORT_TERM_PROTECTIVE);
        assertThat(first.issueCount()).isEqualTo(2);
        assertThat(first.issuesAffectingCurrent()).isEqualTo(1);
        assertThat(first.mentionsPfas()).isTrue();
        assertThat(first.addressesWildfire()).isNull();
        assertThat(first.checkedByHand()).isTrue();
        FiveYearReviewRow second = parsed.rows().get(1);
        assertThat(second.protectiveness()).isNull();
        assertThat(second.issueCount()).isZero();
        assertThat(second.issuesJson()).isEqualTo("[]");
        assertThat(second.checkedByHand()).isFalse();
    }

    @Test
    void badRows_areAllReportedByKind() throws IOException {
        FiveYearReviewLoader.Parsed parsed = loader.parse(write("""
                {"meta":{"schema_version":1},
                 "data":[
                  {"epa_id":"GAD000000001","signed_date":"2024-09-20","report_url":"https://www.epa.gov/a"},
                  {"epa_id":"GAD000000001","signed_date":"2024-09-20","report_url":"https://www.epa.gov/a"},
                  {"epa_id":"GAD000000003","signed_date":"2027-01-01","report_url":"https://www.epa.gov/a"},
                  {"epa_id":"GAD000000004","signed_date":"09/20/2024","report_url":"https://www.epa.gov/a"},
                  {"epa_id":"GAD000000005","signed_date":"2024-09-20","sitewide_protectiveness":"Protective",
                   "report_url":"https://www.epa.gov/a"},
                  {"epa_id":"GAD000000006","signed_date":"2024-09-20","report_url":"http://www.epa.gov/a"},
                  {"epa_id":"GAD000000007","signed_date":"2024-09-20","report_url":"https://epa.gov.example.com/a"},
                  {"epa_id":"GAD000000008","signed_date":"2024-09-20","next_review_due":"2020-01-01",
                   "report_url":"https://www.epa.gov/a"},
                  {"epa_id":"GAD000000009","report_url":"https://www.epa.gov/a"},
                  {"epa_id":"","signed_date":"2024-09-20","report_url":"https://www.epa.gov/a"},
                  {"epa_id":"GAD000000010","signed_date":"2024-09-20","mentions_pfas":"yes",
                   "report_url":"https://www.epa.gov/a"}
                 ]}
                """));

        assertThat(parsed.rows()).extracting(FiveYearReviewRow::epaId).containsExactly("GAD000000001");
        assertThat(parsed.problems()).anySatisfy(p -> assertThat(p).startsWith("duplicate epa_id (1)"))
                .anySatisfy(p -> assertThat(p).startsWith("signed_date out of range (1)"))
                .anySatisfy(p -> assertThat(p).startsWith("signed_date is not a YYYY-MM-DD date (1)"))
                .anySatisfy(p -> assertThat(p).startsWith("unknown sitewide_protectiveness (1)"))
                .anySatisfy(p -> assertThat(p).startsWith("report_url is not an https link on epa.gov (2)"))
                .anySatisfy(p -> assertThat(p).startsWith("next_review_due is not after signed_date (1)"))
                .anySatisfy(p -> assertThat(p).startsWith("signed_date missing (1)"))
                .anySatisfy(p -> assertThat(p).startsWith("epa_id missing or malformed (1)"))
                .anySatisfy(p -> assertThat(p).startsWith("mentions_pfas is not true, false or null (1)"));
    }

    @Test
    void wrongSchemaVersionOrShape_isAProblem() throws IOException {
        assertThat(loader.parse(write("{\"meta\":{\"schema_version\":2},\"data\":[]}")).problems())
                .containsExactly("meta.schema_version is not 1 (1): 2");
        assertThat(loader.parse(write("{\"meta\":{\"schema_version\":1}}")).problems())
                .containsExactly("data is not an array (1): data");
        assertThatThrownBy(() -> loader.parse(write("[1,2]"))).isInstanceOf(SourceRejectedException.class)
                .hasMessageContaining("file is not a JSON object");
        assertThatThrownBy(() -> loader.parse(write("{\"data\":["))).isInstanceOf(SourceRejectedException.class)
                .hasMessageContaining("not valid JSON");
    }

    @Test
    void totalDataMustMatchTheRows() throws IOException {
        assertThat(loader.parse(write("""
                {"meta":{"schema_version":1,"total_data":3},"data":[
                 {"epa_id":"GAD000000001","signed_date":"2024-09-20","report_url":"https://www.epa.gov/a"}]}
                """)).problems()).containsExactly("meta.total_data does not match the rows (1): 3 vs 1");
    }

    @Test
    void onlyEpaHttpsLinksAreAccepted() {
        assertThat(FiveYearReviewLoader.isEpaHttpsUrl("https://semspub.epa.gov/src/document/01/1")).isTrue();
        assertThat(FiveYearReviewLoader.isEpaHttpsUrl("https://epa.gov/x")).isTrue();
        assertThat(FiveYearReviewLoader.isEpaHttpsUrl("http://www.epa.gov/x")).isFalse();
        assertThat(FiveYearReviewLoader.isEpaHttpsUrl("https://notepa.gov/x")).isFalse();
        assertThat(FiveYearReviewLoader.isEpaHttpsUrl("https://www.epa.gov.evil.com/x")).isFalse();
        assertThat(FiveYearReviewLoader.isEpaHttpsUrl("https://user@www.epa.gov/x")).isFalse();
        assertThat(FiveYearReviewLoader.isEpaHttpsUrl("https://www.epa.gov:8443/x")).isFalse();
        assertThat(FiveYearReviewLoader.isEpaHttpsUrl("javascript:alert(1)")).isFalse();
        assertThat(FiveYearReviewLoader.isEpaHttpsUrl(null)).isFalse();
    }

    private Path write(String json) throws IOException {
        return Files.writeString(Files.createTempFile(dir, "fyr", ".json"), json);
    }
}
