package com.siteplain.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.siteplain.config.DataProperties;
import com.siteplain.data.loader.SeoPageCacheBuilder;
import com.siteplain.service.FiveYearReviewRefresh;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Loads a five-year review file into real Postgres and renders the site page block. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DATASOURCE_URL", matches = ".+")
class FiveYearReviewIntegrationTest {

    private static final String SITE = "TXR000000901";
    private static final String OTHER = "TXR000000902";

    @Autowired
    private FiveYearReviewRefresh refresh;

    @Autowired
    private DataProperties dataProperties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SeoPageCacheBuilder seoPageCacheBuilder;

    @Autowired
    private MockMvc mockMvc;

    @TempDir
    Path dir;

    private String originalUrl;

    @BeforeEach
    void setUp() {
        originalUrl = dataProperties.getFiveYearReviewsUrl();
        cleanup();
        for (String id : new String[] {SITE, OTHER}) {
            jdbcTemplate.update("""
                    INSERT INTO npl_site_boundaries (epa_id, site_name, state_code, npl_status_code, epa_url, geom)
                    VALUES (?, 'REVIEW TEST SITE', 'TX', 'F', 'www.epa.gov/superfund/review-test',
                      ST_Multi(ST_GeomFromText('POLYGON((-97.06 32.82, -97.05 32.82, -97.05 32.83, -97.06 32.83, -97.06 32.82))', 4326)))
                    """, id);
            jdbcTemplate.update("""
                    INSERT INTO npl_human_exposure (epa_id, humexposurestscode, npl_status, site_name, state_code, epa_url, loaded_at)
                    VALUES (?, 'HEUC', 'F', 'REVIEW TEST SITE', 'TX', 'www.epa.gov/superfund/review-test', TIMESTAMP '2026-10-10 06:30:00')
                    """, id);
        }
        seoPageCacheBuilder.rebuild();
    }

    @AfterEach
    void cleanup() {
        dataProperties.setFiveYearReviewsUrl(originalUrl);
        jdbcTemplate.update("DELETE FROM npl_five_year_review");
        jdbcTemplate.update("DELETE FROM npl_five_year_review_staging");
        jdbcTemplate.update("DELETE FROM data_source_state WHERE dataset = 'five_year_reviews'");
        jdbcTemplate.update("DELETE FROM site_seo_page_cache WHERE epa_id IN (?, ?)", SITE, OTHER);
        jdbcTemplate.update("DELETE FROM npl_human_exposure WHERE epa_id IN (?, ?)", SITE, OTHER);
        jdbcTemplate.update("DELETE FROM npl_site_boundaries WHERE epa_id IN (?, ?)", SITE, OTHER);
    }

    @Test
    void goodFile_loadsAndShowsOnTheSitePage_thenUnchangedIsSkipped() throws Exception {
        dataProperties.setFiveYearReviewsUrl(write("good.json", goodFile()).toUri().toString());

        refresh.refresh();

        assertThat(count("npl_five_year_review")).isEqualTo(2);
        assertThat(count("npl_five_year_review_staging")).isZero();
        assertThat(state().get("last_status")).isEqualTo("LOADED");
        assertThat(state().get("row_count")).isEqualTo(2);

        String html = page(SITE);
        assertThat(html).contains("EPA's latest five-year review")
                .contains("September 20, 2024")
                .contains("Protective in the short term")
                .contains("2 issues listed, 1 affecting protectiveness now")
                .contains("Next review due")
                .contains("https://semspub.epa.gov/src/document/06/100000901");

        refresh.refresh();
        assertThat(state().get("last_status")).isEqualTo("UNCHANGED");
        assertThat(count("npl_five_year_review")).isEqualTo(2);
    }

    @Test
    void rejectedFile_keepsTheLiveReviewsAndRecordsTheFailure() throws Exception {
        dataProperties.setFiveYearReviewsUrl(write("good.json", goodFile()).toUri().toString());
        refresh.refresh();

        dataProperties.setFiveYearReviewsUrl(write("bad.json", goodFile().replace("SHORT_TERM_PROTECTIVE", "Fine"))
                .toUri().toString());
        refresh.refresh();

        assertThat(count("npl_five_year_review")).isEqualTo(2);
        assertThat(count("npl_five_year_review_staging")).isZero();
        assertThat(state().get("last_status")).isEqualTo("FAILED");
        assertThat((String) state().get("last_error")).contains("unknown sitewide_protectiveness (1): TXR000000901 Fine");
        assertThat(page(SITE)).contains("Protective in the short term");
    }

    @Test
    void unmatchedIds_areRejectedByTheGate() throws Exception {
        dataProperties.setFiveYearReviewsUrl(write("unmatched.json",
                goodFile().replace(SITE, "TXR000000999").replace(OTHER, "TXR000000998")).toUri().toString());

        refresh.refresh();

        assertThat(count("npl_five_year_review")).isZero();
        assertThat((String) state().get("last_error")).contains("only 0 of 2 review rows match a site");
    }

    @Test
    void featureOff_loadsNothingAndHidesTheBlock() throws Exception {
        dataProperties.setFiveYearReviewsUrl(write("good.json", goodFile()).toUri().toString());
        refresh.refresh();
        dataProperties.setFiveYearReviewsUrl("");

        refresh.refresh();

        assertThat(state().get("last_status")).isEqualTo("LOADED");
        assertThat(page(SITE)).doesNotContain("five-year review");
    }

    @Test
    void siteWithNoReview_showsNoBlock() throws Exception {
        dataProperties.setFiveYearReviewsUrl(write("one.json", """
                {"meta":{"schema_version":1,"total_data":1},"data":[
                 {"epa_id":"%s","signed_date":"2015-01-05","next_review_due":"2020-01-05","sitewide_protectiveness":"PROTECTIVE",
                  "report_url":"https://www.epa.gov/superfund/review-test"}]}
                """.formatted(OTHER)).toUri().toString());
        refresh.refresh();

        assertThat(page(SITE)).doesNotContain("five-year review");
        assertThat(page(OTHER)).contains("No issues listed").contains("Next review was due").contains("January 5, 2020")
                .contains("EPA may have signed a newer review");
    }

    private String goodFile() {
        return """
                {"meta":{"schema_version":1,"generated_at":"2026-12-01T00:00:00Z","total_data":2},"data":[
                 {"epa_id":"%s","review_number":3,"signed_date":"2024-09-20","next_review_due":"2099-09-20",
                  "sitewide_protectiveness":"SHORT_TERM_PROTECTIVE",
                  "issues":[{"issue":"Deed notice not recorded","affects_current":false,"affects_future":true},
                            {"issue":"Vapor intrusion not evaluated","affects_current":true,"affects_future":true}],
                  "report_url":"https://semspub.epa.gov/src/document/06/100000901","checked_by_hand":true},
                 {"epa_id":"%s","signed_date":"2023-05-01","sitewide_protectiveness":"PROTECTIVE",
                  "report_url":"https://www.epa.gov/superfund/review-test"}]}
                """.formatted(SITE, OTHER);
    }

    private String page(String epaId) throws Exception {
        return mockMvc.perform(get("/site/" + epaId)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private Path write(String name, String json) throws Exception {
        return Files.writeString(dir.resolve(name), json);
    }

    private Map<String, Object> state() {
        return jdbcTemplate.queryForMap("SELECT * FROM data_source_state WHERE dataset = 'five_year_reviews'");
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
