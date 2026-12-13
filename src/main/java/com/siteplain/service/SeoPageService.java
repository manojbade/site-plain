package com.siteplain.service;

import com.siteplain.config.DataProperties;
import com.siteplain.data.repository.FiveYearReviewRepository;
import com.siteplain.data.repository.HumanExposureRepository;
import com.siteplain.data.repository.SeoPageRepository;
import com.siteplain.data.repository.StatePageRepository;
import com.siteplain.domain.view.SitePageViewModel;
import com.siteplain.domain.view.StatePageViewModel;
import com.siteplain.support.DisplayDates;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class SeoPageService {

    private final SeoPageRepository seoPageRepository;
    private final StatePageRepository statePageRepository;
    private final HumanExposureRepository humanExposureRepository;
    private final FiveYearReviewRepository fiveYearReviewRepository;
    private final DataProperties dataProperties;
    private final Clock clock = Clock.systemUTC();

    public SeoPageService(SeoPageRepository seoPageRepository,
                          StatePageRepository statePageRepository,
                          HumanExposureRepository humanExposureRepository,
                          FiveYearReviewRepository fiveYearReviewRepository,
                          DataProperties dataProperties) {
        this.seoPageRepository = seoPageRepository;
        this.statePageRepository = statePageRepository;
        this.humanExposureRepository = humanExposureRepository;
        this.fiveYearReviewRepository = fiveYearReviewRepository;
        this.dataProperties = dataProperties;
    }

    public Optional<SitePageViewModel> buildSitePage(String epaId) {
        String id = epaId.toUpperCase(Locale.ROOT);
        return seoPageRepository.findByEpaId(id)
                .map(pageData -> new SitePageViewModel(
                        pageData,
                        DisplayDates.format(humanExposureRepository.statusAsOfDate().orElse(null)),
                        // Unsetting SITEPLAIN_DATA_FIVE_YEAR_REVIEWS_URL hides the block even with rows loaded.
                        dataProperties.isFiveYearReviewsEnabled() ? fiveYearReviewRepository.findByEpaId(id).orElse(null) : null,
                        LocalDate.now(clock)
                ));
    }

    public Optional<StatePageViewModel> buildStatePage(String stateCode) {
        String normalized = stateCode.toUpperCase(Locale.ROOT);
        return statePageRepository.findByStateCode(normalized)
                .map(summary -> new StatePageViewModel(
                        summary.stateCode(),
                        summary.stateName(),
                        summary.siteCount(),
                        seoPageRepository.findByStateCode(normalized)
                ));
    }
}
