package com.siteplain.data.repository;

import com.siteplain.data.loader.FiveYearReviewRow;
import com.siteplain.domain.model.FiveYearReview;
import com.siteplain.domain.model.Protectiveness;
import java.sql.Date;
import java.sql.Types;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** npl_five_year_review (V8): the latest EPA five-year review per site, and its staging copy. */
@Repository
public class FiveYearReviewRepository {

    private final JdbcTemplate jdbcTemplate;

    public FiveYearReviewRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void clearStaging() {
        jdbcTemplate.update("TRUNCATE npl_five_year_review_staging");
    }

    public void insertStaging(List<FiveYearReviewRow> rows) {
        jdbcTemplate.batchUpdate("""
                INSERT INTO npl_five_year_review_staging
                  (epa_id, review_number, signed_date, next_review_due, sitewide_protectiveness, issue_count,
                   issues_affecting_current, issues, addresses_flooding, addresses_wildfire, mentions_pfas,
                   report_url, checked_by_hand, loaded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, now())
                """, rows, 500, (ps, row) -> {
            ps.setString(1, row.epaId());
            ps.setObject(2, row.reviewNumber(), Types.INTEGER);
            ps.setDate(3, Date.valueOf(row.signedDate()));
            ps.setDate(4, row.nextReviewDue() == null ? null : Date.valueOf(row.nextReviewDue()));
            ps.setString(5, row.protectiveness() == null ? null : row.protectiveness().name());
            ps.setInt(6, row.issueCount());
            ps.setInt(7, row.issuesAffectingCurrent());
            ps.setString(8, row.issuesJson());
            ps.setObject(9, row.addressesFlooding(), Types.BOOLEAN);
            ps.setObject(10, row.addressesWildfire(), Types.BOOLEAN);
            ps.setObject(11, row.mentionsPfas(), Types.BOOLEAN);
            ps.setString(12, row.reportUrl());
            ps.setBoolean(13, row.checkedByHand());
        });
    }

    public int stagingCount() {
        return count("SELECT count(*) FROM npl_five_year_review_staging");
    }

    /** Staged rows whose EPA ID is a site in the live human exposure feed. */
    public int stagingMatchedToKnownSites() {
        return count("""
                SELECT count(*) FROM npl_five_year_review_staging r
                WHERE EXISTS (SELECT 1 FROM npl_human_exposure h WHERE h.epa_id = r.epa_id)
                """);
    }

    public int liveCount() {
        return count("SELECT count(*) FROM npl_five_year_review");
    }

    public void replaceLiveFromStaging() {
        jdbcTemplate.update("DELETE FROM npl_five_year_review");
        jdbcTemplate.update("""
                INSERT INTO npl_five_year_review
                SELECT * FROM npl_five_year_review_staging
                """);
    }

    public void analyzeLive() {
        jdbcTemplate.execute("ANALYZE npl_five_year_review");
    }

    public Optional<FiveYearReview> findByEpaId(String epaId) {
        return jdbcTemplate.query("""
                SELECT epa_id, review_number, signed_date, next_review_due, sitewide_protectiveness,
                       issue_count, issues_affecting_current, report_url, checked_by_hand
                FROM npl_five_year_review
                WHERE epa_id = ?
                """, (rs, rowNum) -> new FiveYearReview(
                rs.getString("epa_id"),
                (Integer) rs.getObject("review_number"),
                rs.getDate("signed_date").toLocalDate(),
                rs.getDate("next_review_due") == null ? null : rs.getDate("next_review_due").toLocalDate(),
                Protectiveness.fromCode(rs.getString("sitewide_protectiveness")).orElse(null),
                rs.getInt("issue_count"),
                rs.getInt("issues_affecting_current"),
                rs.getString("report_url"),
                rs.getBoolean("checked_by_hand")
        ), epaId).stream().findFirst();
    }

    private int count(String sql) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class);
        return count == null ? 0 : count;
    }
}
