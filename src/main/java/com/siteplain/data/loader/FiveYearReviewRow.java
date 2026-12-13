package com.siteplain.data.loader;

import com.siteplain.domain.model.Protectiveness;
import java.time.LocalDate;

/** One validated row of the five-year review file, ready for staging. issuesJson is the row's issues array. */
public record FiveYearReviewRow(
        String epaId,
        Integer reviewNumber,
        LocalDate signedDate,
        LocalDate nextReviewDue,
        Protectiveness protectiveness,
        int issueCount,
        int issuesAffectingCurrent,
        String issuesJson,
        Boolean addressesFlooding,
        Boolean addressesWildfire,
        Boolean mentionsPfas,
        String reportUrl,
        boolean checkedByHand
) {
}
