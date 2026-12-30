# Specification Quality Checklist: Close download and linking safety gaps

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-12-22
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] No implementation details (languages, frameworks, APIs)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders
- [x] All mandatory sections completed

## Requirement Completeness

- [x] No [NEEDS CLARIFICATION] markers remain (FR-022 settled by /speckit-clarify on 2026-12-24)
- [x] Requirements are testable and unambiguous
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [x] All acceptance scenarios are defined
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature Readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [x] Feature meets measurable outcomes defined in Success Criteria
- [x] No implementation details leak into specification

## Notes

- The users are the release team running a command-line pipeline, so HTTP statuses,
  exit statuses, `-r` and Jenkins are part of what they see, not implementation
  details. No class, method or library is named in the requirements.
- The one open decision (synonyms) was settled by the user before the spec was
  written: primary gene name only. It is recorded under Assumptions.
- User Story 4 depended on PR #20, which merged on 2026-12-23 (c69ef30).
- 2026-12-24: User Stories 5 and 6 (FR-018 to FR-023, SC-007 to SC-009) added from the
  rest of issue #26. FR-022's open point (where each minimum comes from) was settled by
  `/speckit-clarify` the same day: a fixed number per resource.
- 2026-12-25: FR-024 to FR-028 added after `/speckit-analyze` and the adversarial review
  of #44; the two decisions (a failed download stops the release; the shared download
  refuses HTML) are the user's, recorded under Clarifications. Re-checked: 16/16.
- 2026-12-25: FR-029 (waits between attempts) and FR-030 (UniProt results that do not
  parse) added after the second adversarial review of #44; the two decisions (accept
  that ZINC15 stops the release; wait between attempts) are the user's, recorded under
  Clarifications. Re-checked: 16/16.
- 2026-12-26: after the third adversarial review of #44: FR-026, FR-030 and SC-009
  reworded (read timeouts, UniProt batch retries, what the pair check can promise), and
  the ZINC15 procedure, the graph-match limit and the recovery after a refusal added;
  the decisions are the user's, recorded under Clarifications. Re-checked: 16/16.
- 2026-12-26: after the fourth adversarial review of #44: FR-006 (fresh downloads in the
  summary), FR-026 and FR-030 (UniProt limits by the clock) amended; the ZINC15
  decision changed to removing the 6 resources that check listings; the unknown
  origin of the insertion job's tarball recorded as an assumption to settle before
  User Story 2 merges. The decisions are the user's, under Clarifications.
  Re-checked: 16/16.
- 2026-12-27: the insertion job's tarball settled (nothing creates it): the "Release
  pipeline" assumption now records one `Jenkinsfile-Insertion` change, copying the
  download job's files into its `downloads` folder, and the "Not known" assumption is
  removed. The decision is the user's, under Clarifications. Re-checked: 16/16.
- 2026-12-28: after a review of #44 (finding H1): User Story 7 (the download verifier),
  FR-031 to FR-033 and SC-010 added; User Story 2's story text narrowed to what it adds
  beyond the verifier; the ZINC15 assumption changed to waiting on ZINC for automated
  access, with old files or skipping as the fallback; and (finding H2) the procedure for
  a download that keeps failing at release time added as an assumption and edge case.
  The decisions are the user's, under Clarifications. Re-checked: 16/16.
- 2026-12-28: after the sixth, agent review of #44: FR-031 (an empty file fails),
  FR-032 (integer test, per-file allowances) and FR-033 (the listing only from a
  required option) amended, FR-034 (carried-over files) added; the procedure for a
  download that keeps failing narrowed to carrying over the previous release's file,
  once, recorded in `carried_over.txt`, which needs constitution 0.2.0 (principle I's
  exception, its own pull request); the ZINC15 assumption follows it; User Story 3's
  "today" corrected. The decisions are the user's, under Clarifications.
  Re-checked: 16/16.
- 2026-12-28: after the seventh, agent review of #44: FR-035 (the verifier checks
  `carried_over.txt` against the previous release) added; FR-032 and FR-033 amended
  (allowances 0 to 99 named as such, unknown prefixes and a listing naming no expected
  file fail, allowances for unknown or repeated paths refused); FR-034 waits for User
  Story 2; a skipped resource is restored only after the insertion job. The decisions
  are the user's, under Clarifications. Re-checked: 16/16.
- 2026-12-28: after the eighth, agent review of #44: FR-035 extended (a carried-over
  file must be in the previous listing, and in the previous release's `downloaded.txt`
  with the same SHA-256, or checked by hand when there is none), FR-036 (the download
  record) and the record-file format added; one gate for carry-over (User Story 2,
  FR-034, FR-035); a skipped resource restored only after the insertion job has
  succeeded or been finished, including any resume; SC-010 covers FR-035. The
  decision is the user's, under Clarifications. Re-checked: 16/16.
- 2026-12-29: after the ninth, agent review of #44 (stop rule: only HIGH fixed here):
  FR-035 no longer allows a carry-over from a release without `downloaded.txt`, and the
  check by hand is removed; for the next release, ZincTarget and ZincSubstances are
  skipped unless ZINC gives automated access. The decision is the user's, under
  Clarifications. MEDIUM and LOW findings are recorded in T074, T080 and T082.
  Re-checked: 16/16.
- 2026-12-29: after the re-review of #44 at d33af7f: FR-037 added (every expected file
  downloaded this release or declared carried over); FR-036 gains the release in each
  line, from a `releaseNumber` in `config.properties`, how the record is written and what it proves; FR-035
  needs the previous records only when this release carries a file over. The ninth
  review's notes parked in tasks are now requirements or plain task text. Re-checked:
  16/16.
  Also from that re-review (low findings): R15's ZINC text says the files are
  skipped next release; carry-over also requires the previous release not to have
  skipped or refused the resource; scripts use `S3_RELEASE_DIRECTORY_URL`; #44 merges
  after #54. The release number for `downloaded.txt` comes from `config.properties`
  (`releaseNumber`), the user's choice over a command-line option.
- 2026-12-29: after the reviews of #54 at 3c538a9: carry-over also waits for User Story
  6a's check (a minimum of 1 for every resource; FR-034, the procedure, the delivery
  order); the carry-over's "resource's checks" are that minimum and the resource's
  processing, with no "before that" case; the constitution amendment is 0.2.0, not
  1.0.0. Re-checked: 16/16. After an agent review of that change: the gate cites all of
  User Story 6a (T050 to T059), the pair counter included; the minimum is checked for
  the resource with the carried-over file in place, not for the file alone; the plan
  cites constitution 0.2.0. Re-checked: 16/16.
- 2026-12-30: after the re-review of #44 at a1c462d: FR-037 gains its recovery (delete
  the file, run the download job again) and T083's merge timing; the record files say
  a malformed `downloaded.txt` line is ignored with a warning and each line is written
  in one write; T077 has the insertion-notes condition; the plan's file list has the
  `releaseNumber` work. Re-checked: 16/16. After an agent re-review of that change: a
  newline is written first when `downloaded.txt` does not end with one; T083's merge
  timing is stated by what the current release's files were downloaded by; the
  recovery covers a whole leftover folder; the release-notes paragraph in
  contracts/cli.md is back under its bullet. Re-checked: 16/16.
