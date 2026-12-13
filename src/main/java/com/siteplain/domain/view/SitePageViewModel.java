package com.siteplain.domain.view;

import com.siteplain.domain.model.FiveYearReview;
import com.siteplain.domain.model.SeoPageData;
import com.siteplain.support.DisplayDates;
import com.siteplain.support.StateNames;
import java.time.LocalDate;

/** fiveYearReview is null when the feature is off or the site has no review in the data. */
public record SitePageViewModel(
        SeoPageData pageData,
        String exposureStatusAsOf,
        FiveYearReview fiveYearReview,
        LocalDate today
) {

    public SitePageViewModel(SeoPageData pageData, String exposureStatusAsOf) {
        this(pageData, exposureStatusAsOf, null, null);
    }

    public boolean hasFiveYearReview() {
        return fiveYearReview != null;
    }

    public String reviewSignedDate() {
        return fiveYearReview == null ? null : DisplayDates.format(fiveYearReview.signedDate());
    }

    public String reviewNextDue() {
        return fiveYearReview == null ? null : DisplayDates.format(fiveYearReview.nextReviewDue());
    }

    public boolean reviewNextDuePassed() {
        return fiveYearReview != null && today != null && fiveYearReview.nextReviewPastDue(today);
    }

    /** "No issues listed", "1 issue listed, and it affects protectiveness now", and so on. */
    public String reviewIssuesSummary() {
        if (fiveYearReview == null) {
            return null;
        }
        int total = fiveYearReview.issueCount();
        int now = fiveYearReview.issuesAffectingCurrent();
        if (total == 0) {
            return "No issues listed";
        }
        String listed = total == 1 ? "1 issue listed" : total + " issues listed";
        if (now == 0) {
            return listed + ", none affecting protectiveness now";
        }
        if (total == 1) {
            return listed + ", and it affects protectiveness now";
        }
        return listed + ", " + now + " affecting protectiveness now";
    }

    public String metaDescription() {
        StringBuilder description = new StringBuilder(pageData.siteName())
                .append(" is an active EPA Superfund site");
        if (pageData.stateCode() != null && !pageData.stateCode().isBlank()) {
            description.append(" in ").append(StateNames.nameFor(pageData.stateCode()));
        }
        description.append(". ").append(pageData.exposureStatusLabel()).append(". ");
        if (pageData.hasBoundary()) {
            description.append("Enter your address to see your distance from this site.");
        } else {
            description.append("EPA has not published a boundary for this site.");
        }
        return description.toString();
    }

    /** Full state name for the state link, or null when the site has no known state. */
    public String stateName() {
        String code = pageData.stateCode();
        if (code == null || code.isBlank() || !StateNames.isKnown(code)) {
            return null;
        }
        return StateNames.nameFor(code);
    }
}
