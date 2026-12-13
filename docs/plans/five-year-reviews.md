# Plan: EPA five-year reviews on site pages

Status, December 13, 2026: the app side is built and merged into this branch, and it is **off**. Nothing changes on site-plain.com until `SITEPLAIN_DATA_FIVE_YEAR_REVIEWS_URL` is set. The pipeline that makes the data file is not written yet; that is the next piece of work (section 5).

This page is meant to be enough to pick the work up cold, in a fresh Claude Code session or by hand. Read sections 1, 3 and 9 first.

Contents:

1. [What and why](#1-what-and-why)
2. [What a site page shows](#2-what-a-site-page-shows)
3. [The data file](#3-the-data-file)
4. [App side (done)](#4-app-side-done)
5. [Pipeline (to build)](#5-pipeline-to-build)
6. [Turning it on](#6-turning-it-on)
7. [Phase 2: flooding, wildfire, PFAS](#7-phase-2-flooding-wildfire-pfas)
8. [Open questions](#8-open-questions)
9. [Checklist](#9-checklist)

---

## 1. What and why

Every five years EPA reviews each Superfund site where waste is left in place and asks whether the cleanup still protects people and the environment. The answer is a **protectiveness determination**, and the review lists **issues and recommendations** (for example, "vapor intrusion not evaluated"), each marked as affecting current or future protectiveness.

EPA publishes the reviews as PDFs. EPA's public five-year review search lists reviews by site and date, but (checked December 2026) it does not give the protectiveness determination or the issues as data, and offers no bulk download. So "is the cleanup near me still working, and what did EPA say is wrong?" can only be answered today by opening a long PDF.

EPA's Inspector General looked at 37 reviews by hand (report 26-E-0019, March 25, 2026, federal facility sites only) and found 16 did not address flooding. Nobody publishes this across all sites.

Site Plain already has a page for every active NPL site (`/site/{epaId}`). This adds one block to that page: the latest review's date, EPA's finding, how many issues, when the next review is due, and a link to the review.

What this is **not**: Site Plain does not judge the cleanup itself. It reports what EPA wrote, says that it is a summary, and links the review as the official record.

## 2. What a site page shows

A block titled "EPA's latest five-year review", in the left column under the exposure pathways, only when the site has a row:

| Field | Shown as |
|---|---|
| Signed | `September 20, 2024` |
| EPA's finding | `Protective`, `Protective in the short term`, `Will be protective`, `Protectiveness deferred`, `Not protective`, or `Not stated in this summary` |
| Issues | `No issues listed` / `2 issues listed, none affecting protectiveness now` / `2 issues listed, 1 affecting protectiveness now` |
| Next review due | the date; once it has passed, the label becomes "Next review was due" and a note says EPA may have signed a newer review this summary does not include yet |

Then one plain sentence explaining the finding (from `Protectiveness.explanation()`), the line "Site Plain summarized this from EPA's review. The review itself is the official record.", and a link "Read the review on EPA's site" to `report_url`.

Template: `src/main/resources/templates/site.html`. Wording helpers: `SitePageViewModel` (`reviewIssuesSummary()` and friends) and `Protectiveness`.

## 3. The data file

One JSON file, built offline by the pipeline (section 5) and published as a GitHub release asset, the same way the boundary file is (see [../data/README.md](../data/README.md) section 4.2). The app downloads it from `SITEPLAIN_DATA_FIVE_YEAR_REVIEWS_URL`.

One row per site: the **most recent signed** review only.

```json
{
  "meta": {
    "schema_version": 1,
    "generated_at": "2026-12-20T00:00:00Z",
    "total_data": 1412
  },
  "data": [
    {
      "epa_id": "GAD000000001",
      "review_number": 4,
      "signed_date": "2024-09-20",
      "next_review_due": "2029-09-20",
      "sitewide_protectiveness": "SHORT_TERM_PROTECTIVE",
      "issues": [
        {
          "issue": "Institutional controls are not in place on the north parcel",
          "recommendation": "Record the environmental covenant",
          "affects_current": false,
          "affects_future": true,
          "party": "EPA/State",
          "milestone_date": "2026-09-30"
        }
      ],
      "addresses_flooding": null,
      "addresses_wildfire": null,
      "mentions_pfas": null,
      "report_url": "https://semspub.epa.gov/...",
      "checked_by_hand": false
    }
  ]
}
```

Rules the app enforces (`FiveYearReviewLoader`). Any broken rule rejects the **whole file**; live data stays as it was. The pipeline is ours, so a bad row is a pipeline bug, not something to skip.

| Field | Rule |
|---|---|
| `meta.schema_version` | must be `1` |
| `meta.total_data` | optional; if present must equal the number of rows |
| `epa_id` | required, unique, two letters then 6 to 18 letters or digits; uppercased on load |
| `signed_date` | required, `YYYY-MM-DD`, not in the future, not before 1985 |
| `next_review_due` | optional `YYYY-MM-DD`, must be after `signed_date` |
| `review_number` | optional whole number 1 to 20 |
| `sitewide_protectiveness` | `PROTECTIVE`, `SHORT_TERM_PROTECTIVE`, `WILL_BE_PROTECTIVE`, `DEFERRED`, `NOT_PROTECTIVE`, or `null` when the review states none (some reviews give only operable-unit determinations) |
| `issues` | optional array; each item needs a non-empty `issue`. `affects_current: true` items are counted for the page. The whole array is stored as `jsonb` for later use |
| `addresses_flooding`, `addresses_wildfire`, `mentions_pfas` | `true`, `false` or `null`. Stored, not shown yet (section 7) |
| `report_url` | required, `https`, host `epa.gov` or a subdomain of it, no port or user info. It goes on public pages, so nothing else is accepted |
| `checked_by_hand` | `true` once a person compared the row to the PDF. Default `false` |

Gates after the rows pass (`FiveYearReviewRefresh.gateProblems`):

- at least one row;
- at least 90% of `epa_id`s are sites in the live human exposure feed (`npl_human_exposure`), which lists every NPL site, Final or deleted;
- not under half of the rows already live (a broken pipeline run must not wipe the block off most pages).

## 4. App side (done)

All of this is on the branch and covered by tests. File map:

| File | Role |
|---|---|
| `src/main/resources/db/migration/V8__five_year_reviews.sql` | `npl_five_year_review` and `npl_five_year_review_staging`; adds `five_year_reviews` to the `data_source_state` dataset check |
| `config/DataProperties.java`, `application.properties` | `SITEPLAIN_DATA_FIVE_YEAR_REVIEWS_URL` (unset = off), `..._DOWNLOAD_TIMEOUT` (120s), `..._MAX_SIZE` (32MB) |
| `data/loader/FiveYearReviewLoader.java` | reads the whole file, checks every rule in section 3, groups problems by kind with up to five examples |
| `data/loader/FiveYearReviewRow.java` | one checked row |
| `data/repository/FiveYearReviewRepository.java` | staging insert, gate counts, swap, `findByEpaId` |
| `service/FiveYearReviewRefresh.java` | download, skip when the sha256 is unchanged, parse, stage, gate, swap in its own transaction, record in `data_source_state` |
| `service/DataBootstrapService.java` | calls `FiveYearReviewRefresh.refresh()` after the main refresh, under the same advisory lock |
| `domain/model/FiveYearReview.java`, `Protectiveness.java` | what the page reads; labels and explanations |
| `service/SeoPageService.java`, `domain/view/SitePageViewModel.java`, `templates/site.html` | the page block; hidden whenever the variable is unset, even if rows are loaded |

How it behaves:

- Runs at startup and in the daily 08:30 UTC refresh, after boundaries and exposure, under the same lock.
- **Never throws.** A failed download, a rejected file or a failed swap is logged at ERROR, recorded as `FAILED` in `data_source_state` with the reason, and the live review rows and the rest of the app carry on. It cannot block startup or the main refresh.
- Unchanged file (same URL, same sha256, live row count matches the record): records `UNCHANGED`, no swap.
- Turning it off: unset the variable. The block disappears at once; rows stay in the table and are ignored.

Tests (`mvn test` with a local PostGIS, see section 9):

- `FiveYearReviewLoaderTest`: good file, every kind of bad row, schema version and shape, `total_data`, the `report_url` allow-list.
- `FiveYearReviewRefreshTest`: the three gates.
- `FiveYearReviewIntegrationTest` (needs `TEST_DATASOURCE_URL`): load, page render, unchanged skip, rejected file keeps live rows, unmatched IDs rejected, feature off hides the block, past-due wording.

## 5. Pipeline (to build)

Runs on the Mac, not in the app. Suggested home: a new folder `pipeline/five_year_reviews/` in this repo (Python, like `scripts/convert_npl_to_geojson.py`), or a separate repo if it grows. Output is the file in section 3, published as a release asset.

Steps:

1. **Site list.** Take the EPA IDs from the human exposure feed (`https://www3.epa.gov/semsjson/Human_Exposure_Site_List.json`, the `epaid` field). Keep Final sites first; deleted sites can come later.
2. **Find each site's latest signed review.** Source options, in order of preference, to confirm before writing code (section 8, question 1):
   - a bulk listing or dataset from EPA (ask first; see question 2);
   - EPA's public five-year review search, per site, if its terms and `robots.txt` allow scripted use;
   - the review PDFs themselves on `semspub.epa.gov`.
   Record `review_number`, `signed_date`, the PDF's URL, and `next_review_due` if the listing gives it (otherwise read it from the PDF, or leave it null rather than assuming signed + 5 years).
3. **Download the PDFs** slowly (one at a time, with a pause), cache them on disk by document ID, and never re-download one you have. Respect `robots.txt`.
4. **Extract text** (`pdftotext -layout` or `pypdf`); OCR only the scanned ones.
5. **Pull out the fields.** Recent reviews follow EPA's standard template, which usually has a "Protectiveness Statement(s)" section and an "Issues/Recommendations" table that has "Affect Current Protectiveness" and "Affect Future Protectiveness" columns. Try plain parsing first. Use an LLM only for what parsing misses, and make it return exactly the JSON in section 3 for one review at a time, with the source page number for each value so a person can check it.
6. **Validate locally** with the same rules as the app (section 3), plus: the determination text must literally appear in the PDF text.
7. **Hand-check a sample.** At least 50 sites, spread across EPA regions and all five determinations, compared to the PDF by a person; set `checked_by_hand: true` on those. Write down the error rate. If any determination is wrong, fix the extractor before publishing.
8. **Publish**: `gh release create five-year-reviews-YYYY-MM-DD five_year_reviews.json` (pattern in [../data/README.md](../data/README.md) section 4.2), then set the variable (section 6).

Rerun monthly or quarterly, so newly signed reviews show up.

## 6. Turning it on

1. Publish the file (section 5, step 8).
2. Deploy this branch first with the variable **unset** (V8 runs; nothing visible changes).
3. Set the variable to the release asset URL and redeploy (or wait for the next daily refresh):
   ```bash
   railway variable set SITEPLAIN_DATA_FIVE_YEAR_REVIEWS_URL=https://github.com/manojbade/site-plain/releases/download/<tag>/five_year_reviews.json
   ```
4. Check the logs for `Five-year reviews loaded: N sites`, then:
   ```sql
   SELECT dataset, last_status, row_count, last_error, loaded_at FROM data_source_state WHERE dataset = 'five_year_reviews';
   SELECT sitewide_protectiveness, count(*) FROM npl_five_year_review GROUP BY 1 ORDER BY 2 DESC;
   ```
5. Open three site pages with different findings and compare each to its PDF.

To turn it off: unset the variable and redeploy.

## 7. Phase 2: flooding, wildfire, PFAS

The file already carries `addresses_flooding`, `addresses_wildfire` and `mentions_pfas`, and the table stores them. They are **not shown**, on purpose: whether a review "addresses" flooding is a judgment, and the Inspector General needed people reading each review to decide it. Before showing them:

- write down exactly what counts as "addresses" (a section on climate or extreme weather that assesses the remedy, not a passing mention);
- hand-check at least 100 reviews against that definition;
- show it only as "EPA's review discusses flooding risk" / "does not discuss", never as a safety judgment.

A cross-site page ("reviews that never mention flooding, in a flood zone") is a later step and needs the same care.

## 8. Open questions

1. **Is scripted access to the review PDFs allowed?** My automated fetches of `semspub.epa.gov` were refused with a `robots.txt` disallow (December 2026). Check `robots.txt` and EPA's terms from the Mac before writing the downloader. If it is disallowed, do not work around it: ask EPA (question 2) or use only what the public search page allows.
2. **Does EPA already have this as data?** EPA publishes a yearly five-year review report to Congress; I could not open it to check whether it lists per-site findings, so check that first. Asking EPA's Superfund office for a per-site export, or filing a FOIA request for one, may replace most of step 5. Worth one email before building the extractor.
3. **Operable units.** Some reviews give a determination per operable unit and no sitewide one. Phase 1 sends `null` and the page says "Not stated in this summary". Showing per-unit findings is a later choice.
4. **Federal facility sites** (DoD, DOE) have reviews written by the agency, often in other formats. Expect lower extraction quality; hand-check more of them.
5. **Deleted sites** have reviews too but no Site Plain page today. Out of scope for phase 1.

## 9. Checklist

Done:

- [x] V8 migration, loader, gates, refresh step, page block, tests
- [x] Off by default; verified it does nothing when the variable is unset

Next:

- [ ] Answer open questions 1 and 2 (access and EPA bulk data)
- [ ] Build the pipeline steps 1 to 6 on 20 sites
- [ ] Hand-check those 20; fix the extractor
- [ ] Run on all Final sites; hand-check 50
- [ ] Publish the release; set the variable in production (section 6)
- [ ] Update [../data/README.md](../data/README.md) "Last verified" once it is live

Running the tests locally (PostGIS 16 on port 5433, database `siteplain_test`; any PostGIS database works):

```bash
TEST_DATASOURCE_URL=jdbc:postgresql://localhost:5433/siteplain_test \
TEST_DATASOURCE_USERNAME=postgres TEST_DATASOURCE_PASSWORD=x \
mvn -B test
```

Without `TEST_DATASOURCE_URL` the database tests are skipped and the unit tests still run. Two tests need the open internet (`SourceDownloaderTest.namesTheHost_whenItDoesNotResolve`, `GeocodingServiceIntegrationTest.geocode_census_knownAddress`) and fail in a sandbox that blocks it.
