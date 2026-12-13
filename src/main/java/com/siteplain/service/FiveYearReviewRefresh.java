package com.siteplain.service;

import com.siteplain.config.DataProperties;
import com.siteplain.data.loader.DownloadedFile;
import com.siteplain.data.loader.FiveYearReviewLoader;
import com.siteplain.data.loader.SourceDownloader;
import com.siteplain.data.loader.SourceRejectedException;
import com.siteplain.data.repository.DataSourceRepository;
import com.siteplain.data.repository.DataSourceRepository.DataSourceRecord;
import com.siteplain.data.repository.FiveYearReviewRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Loads the five-year review file after the main refresh, under the same advisory lock, in its own
 * transaction. It is an add-on: it never throws, so a bad review file can never stop startup or the
 * boundary and exposure refresh, and live review rows stay as they were when a refresh fails.
 *
 * Off when SITEPLAIN_DATA_FIVE_YEAR_REVIEWS_URL is unset. See docs/plans/five-year-reviews.md.
 */
@Component
public class FiveYearReviewRefresh {

    private static final Logger log = LoggerFactory.getLogger(FiveYearReviewRefresh.class);

    // Share of review rows whose EPA ID must be a site in the live human exposure feed. Every NPL
    // site, Final or deleted, is in that feed, so a lower share means the IDs are malformed.
    static final double MIN_MATCHED_RATIO = 0.90;
    // A new file may not shrink the live set by more than half: that is a broken pipeline run.
    static final double MIN_KEPT_RATIO = 0.50;

    private final DataProperties dataProperties;
    private final SourceDownloader sourceDownloader;
    private final FiveYearReviewLoader loader;
    private final FiveYearReviewRepository repository;
    private final DataSourceRepository dataSourceRepository;
    private final TransactionTemplate transactionTemplate;

    public FiveYearReviewRefresh(DataProperties dataProperties,
                                 SourceDownloader sourceDownloader,
                                 FiveYearReviewLoader loader,
                                 FiveYearReviewRepository repository,
                                 DataSourceRepository dataSourceRepository,
                                 PlatformTransactionManager transactionManager) {
        this.dataProperties = dataProperties;
        this.sourceDownloader = sourceDownloader;
        this.loader = loader;
        this.repository = repository;
        this.dataSourceRepository = dataSourceRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** Call while holding DataRefreshLock. Never throws. */
    public void refresh() {
        if (!dataProperties.isFiveYearReviewsEnabled()) {
            return;
        }
        String url = dataProperties.getFiveYearReviewsUrl().strip();
        try {
            refreshFrom(url);
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            String reason = DataBootstrapService.describe(e);
            try {
                dataSourceRepository.recordFailure(DataSourceRepository.FIVE_YEAR_REVIEWS, reason);
            } catch (RuntimeException dbError) {
                log.error("Could not record the five-year review failure in data_source_state", dbError);
            }
            if (e instanceof SourceRejectedException || e instanceof IOException) {
                log.error("Five-year review refresh failed; keeping the live reviews: {}", reason);
            } else {
                log.error("Five-year review refresh failed; keeping the live reviews: {}", reason, e);
            }
        } finally {
            try {
                repository.clearStaging();
            } catch (RuntimeException e) {
                log.warn("Could not clear npl_five_year_review_staging", e);
            }
        }
    }

    private void refreshFrom(String url) throws Exception {
        try (DownloadedFile file = sourceDownloader.download(url, FiveYearReviewLoader.SOURCE,
                dataProperties.getFiveYearReviewsDownloadTimeout(), dataProperties.getFiveYearReviewsMaxSize().toBytes())) {
            int liveCount = repository.liveCount();
            DataSourceRecord live = dataSourceRepository.find(DataSourceRepository.FIVE_YEAR_REVIEWS).orElse(null);
            if (live != null && file.sha256().equals(live.sha256()) && url.equals(live.sourceUrl())
                    && live.rowCount() != null && live.rowCount() == liveCount) {
                dataSourceRepository.recordUnchanged(DataSourceRepository.FIVE_YEAR_REVIEWS);
                log.info("Five-year review file unchanged (sha256 {}); keeping the {} live reviews", file.sha256(), liveCount);
                return;
            }
            FiveYearReviewLoader.Parsed parsed = loader.parse(file.path());
            if (!parsed.problems().isEmpty()) {
                throw new SourceRejectedException(FiveYearReviewLoader.SOURCE, parsed.problems());
            }
            repository.clearStaging();
            repository.insertStaging(parsed.rows());
            List<String> problems = gateProblems(repository.stagingCount(), repository.stagingMatchedToKnownSites(), liveCount);
            if (!problems.isEmpty()) {
                throw new SourceRejectedException(FiveYearReviewLoader.SOURCE, problems);
            }
            int rows = parsed.rows().size();
            transactionTemplate.executeWithoutResult(status -> {
                repository.replaceLiveFromStaging();
                dataSourceRepository.recordLoaded(DataSourceRepository.FIVE_YEAR_REVIEWS, file.sourceUrl(), file.sha256(),
                        file.bytes(), file.lastModified(), rows, rows);
            });
            try {
                repository.analyzeLive();
            } catch (RuntimeException e) {
                log.warn("ANALYZE npl_five_year_review failed; autovacuum will analyze later", e);
            }
            log.info("Five-year reviews loaded: {} sites (was {})", rows, liveCount);
        }
    }

    static List<String> gateProblems(int staged, int matched, int liveCount) {
        List<String> problems = new ArrayList<>();
        if (staged == 0) {
            problems.add("no review rows");
            return problems;
        }
        if (matched < staged * MIN_MATCHED_RATIO) {
            problems.add("only " + matched + " of " + staged + " review rows match a site in the human exposure feed, under "
                    + Math.round(MIN_MATCHED_RATIO * 100) + "%");
        }
        if (liveCount > 0 && staged < liveCount * MIN_KEPT_RATIO) {
            problems.add("the file has " + staged + " reviews, under half of the " + liveCount + " live ones");
        }
        return problems;
    }
}
