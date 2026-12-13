package com.siteplain.domain.model;

import java.time.LocalDate;

/** The most recent signed EPA five-year review for one site, as summarized by the review pipeline. */
public record FiveYearReview(
        String epaId,
        Integer reviewNumber,
        LocalDate signedDate,
        LocalDate nextReviewDue,
        Protectiveness protectiveness,
        int issueCount,
        int issuesAffectingCurrent,
        String reportUrl,
        boolean checkedByHand
) {

    /** True when EPA's own schedule put the next review before the given day. */
    public boolean nextReviewPastDue(LocalDate today) {
        return nextReviewDue != null && nextReviewDue.isBefore(today);
    }
}
