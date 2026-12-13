package com.siteplain.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FiveYearReviewRefreshTest {

    @Test
    void gates_acceptAGoodFile() {
        assertThat(FiveYearReviewRefresh.gateProblems(1400, 1390, 1380)).isEmpty();
        assertThat(FiveYearReviewRefresh.gateProblems(40, 40, 0)).isEmpty();
    }

    @Test
    void gates_rejectEmptyUnmatchedOrShrunkenFiles() {
        assertThat(FiveYearReviewRefresh.gateProblems(0, 0, 100)).containsExactly("no review rows");
        assertThat(FiveYearReviewRefresh.gateProblems(100, 80, 0))
                .containsExactly("only 80 of 100 review rows match a site in the human exposure feed, under 90%");
        assertThat(FiveYearReviewRefresh.gateProblems(600, 600, 1400))
                .containsExactly("the file has 600 reviews, under half of the 1400 live ones");
    }
}
