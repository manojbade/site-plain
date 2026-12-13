-- EPA Superfund five-year reviews: one row per site, the most recent signed review. The rows come
-- from a JSON file that an offline pipeline builds from the review PDFs and publishes as a GitHub
-- release asset (see docs/plans/five-year-reviews.md). Nothing reads or writes these tables until
-- SITEPLAIN_DATA_FIVE_YEAR_REVIEWS_URL is set, so this migration is safe while the old deploy serves.
CREATE TABLE npl_five_year_review (
  epa_id                   varchar(20) PRIMARY KEY,
  review_number            integer,
  signed_date              date NOT NULL,
  next_review_due          date,
  sitewide_protectiveness  varchar(32),
  issue_count              integer NOT NULL DEFAULT 0,
  issues_affecting_current integer NOT NULL DEFAULT 0,
  issues                   jsonb NOT NULL DEFAULT '[]'::jsonb,
  addresses_flooding       boolean,
  addresses_wildfire       boolean,
  mentions_pfas            boolean,
  report_url               text NOT NULL,
  checked_by_hand          boolean NOT NULL DEFAULT false,
  loaded_at                timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT npl_five_year_review_protectiveness_check CHECK (sitewide_protectiveness IS NULL OR
    sitewide_protectiveness IN ('PROTECTIVE', 'SHORT_TERM_PROTECTIVE', 'WILL_BE_PROTECTIVE', 'DEFERRED', 'NOT_PROTECTIVE'))
);

CREATE TABLE npl_five_year_review_staging (LIKE npl_five_year_review INCLUDING ALL);

ALTER TABLE data_source_state DROP CONSTRAINT data_source_state_dataset_check;
ALTER TABLE data_source_state ADD CONSTRAINT data_source_state_dataset_check
  CHECK (dataset IN ('npl_boundaries', 'human_exposure', 'five_year_reviews'));
