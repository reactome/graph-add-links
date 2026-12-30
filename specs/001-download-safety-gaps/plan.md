# Implementation Plan: Close download and linking safety gaps

**Branch**: `001-download-safety-gaps` | **Date**: 2026-12-24 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `specs/001-download-safety-gaps/spec.md`

## Summary

Six gaps let a stale, partial or broken file be inserted, or a failure pass unreported.
The approach, from [research.md](./research.md):

- **A run report** (User Story 2) replaces `Main`'s unsafe retry set. It keeps one
  outcome per resource, skips inserting a resource whose download failed, keeps going
  after one resource fails, waits 1, 5 and 15 minutes before retrying a failed resource
  (R19), logs a summary that also lists downloads skipped as fresh, and exits 1 on any
  failure (2 on a usage error, 3 on an unexpected error). Insertion writes are consumed
  and checked, so a failed write fails its own resource (R16). Every other story reports its failures through it, so it
  comes first. In production a failed download fails the Jenkins download job, which
  stops the release until it is fixed (R15, the user's choice; no Jenkinsfile change
  for this). The insertion job is changed, in its own pull request, to copy the
  download job's files from S3 into its `downloads` folder, replacing a tarball that
  nothing creates (R15, T023).
  The ZINC15 resources (#38) fail every download, so until #38 is fixed the 6 that
  also check listings at insertion are removed, in a pull request before the next
  release; for the other 2 the release team has asked ZINC for automated access, and
  otherwise skips them for the next release: the previous release has no record that
  it downloaded them, so they cannot be carried over (FR-035; R15, the user's choice).
- **The shared download** (User Story 1) refuses any status but 200, including a
  redirect the JDK did not follow, and any HTML answer unless the resource expects
  HTML, which also catches a login page behind a followed redirect (R1, the user's
  choice). It already refuses 4xx and 5xx (the JDK throws) and bodies shorter than
  their announced length.
- **`-r` names** (User Story 3) are checked against `identifier-resources.json` before
  anything runs, with exit status 2; a repeated name is refused too.
- **Whole-file writes** (User Story 5): the temp-file-and-move helper moves down to
  `SingleRetriever`, so the two UniProt retrievers can use it. The UniProt mapping also
  stops ignoring `curl` failures and refuses a results answer it cannot parse, after
  retrying the failed batch up to 3 times (R9).
  Every download that had none gets timeouts (R17).
- **One central pair check** (User Story 6) sits on the insertion path and refuses a
  resource whose file maps 0 pairs, or fewer than its new `minimumIdentifierPairs` in
  `identifier-resources.json`.
- **COSMIC** (User Story 4) matches each protein's first gene name only.
- **The download verifier** (User Story 7), which Jenkins runs after every download,
  fails on a missing or empty file, as today for a missing one, and on a file more than
  10% smaller than the same file in the previous release (unless the download job
  allows that one file a larger decrease), matching files by their path in the listing,
  which it now takes only from a required option. Today its size check never matches
  a file (R20).
- **Carry-over** (spec FR-034): when a download keeps failing, the release manager may
  carry the previous release's file over, once, through `downloads/carried_over.txt`,
  which `SingleRetriever` honours; the run lists it as carried over, never as fresh.
  The verifier checks each such line against the previous release's listing, its
  `carried_over.txt` and its `downloaded.txt`, the record of what it really downloaded
  (FR-035, FR-036), and fails any file this release neither downloaded nor declared
  carried over (FR-037). Carry-over is used only once US2, US6a (the check, a minimum of 1, and the pair counter), FR-034 and FR-035 have merged, and
  needs constitution 0.2.0 (principle I's exception), in its own pull request.

## Technical Context

**Language/Version**: Java, source level 1.8 (`pom.xml`), built and tested on Java 11
(CI and the release server's Jenkins).

**Primary Dependencies**: `HttpURLConnection` (JDK) for downloads; `curl` via
`Runtime.exec` for the UniProt ID mapping; JCommander 1.83 (CLI); org.json; Neo4j Java
driver 4.3.6; log4j 2.

**Storage**: downloaded files in the configured download directory; the Reactome graph
database (Neo4j) for insertion and for some processors.

**Testing**: JUnit 5.11, Mockito 4.11, Hamcrest; local `com.sun.net.httpserver.HttpServer`
for HTTP tests. Unit tests touch no network and no graph database.

**Target Platform**: Linux release server, run by hand or from Jenkins.

**Project Type**: command-line batch pipeline (single Maven module).

**Performance Goals**: none new. The checks add a pass over each in-memory map
(proportional to its size) and one status read per download. A run with a resource
that keeps failing takes about 21 minutes longer, for the waits between attempts (R19).

**Constraints**: a failed or refused resource never replaces a good file and is never
inserted; messages carry no credentials or signed URLs; the retry count (4 attempts) and
the freshness rule (a file under 3 whole days old is kept) stay as they are.

**Scale/Scope**: 53 resources in `identifier-resources.json` (47 once the 6 ZINC15 resources that check listings are removed, R15), downloaded in parallel;
the change touches `Main`, the retriever base classes, the two UniProt retrievers, the
COSMIC processor, the resource JSON and the download verifier.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

The constitution is version 0.2.0 (draft), from #54.

| Principle | Check | Before research | After design |
|---|---|---|---|
| I. A wrong link is worse than a missing one | Error pages, cut-short bodies, partial files and files that map too little are refused; a resource that could not be refreshed is reported and not inserted in that run. | Pass (it is the feature's goal) | Pass, with stated limits: <ul><li>a body ended only by closing the connection can't be detected (R2), and an error answer that is neither HTML nor empty is caught only by the minimum pair count (US6), which notices only a loss of more than about half the pairs;</li><li>the principle's "type" check is now made for the shared download (HTML refused), but per-resource column checks stay partial;</li><li>Guide to Pharmacology and ZINC delete their old file before downloading (R3), deliberately;</li><li>a carried-over file (FR-034) is the explicit exception principle I gains in constitution 0.2.0, which must merge first: recorded, checked by SHA-256, mapping at least the resource's minimum (US6a), never two releases in a row, never shown as fresh.</li></ul> |
| II. Each resource stands on its own | Shared code changes (`transferResponseBody` check, `writeLocalFile` move, central pair check) affect every resource, and this plan says so and tests the shared path. Failures are recorded per resource; one resource's failure no longer stops the others' insertion. Parallel downloads write the report safely (R4); same-file locking is unchanged. | Pass | Pass |
| III. Tests prove the change | Every story has unit tests with fakes or a local server ([quickstart.md](./quickstart.md) §1), each seen to fail without its change; live checks are listed in §4. | Pass | Pass |
| IV. Credentials stay out of the repository | New messages give host and path only; `SafeMessages.describe` strips query strings and user info from every reason in the summary; an existing message that printed a full (possibly signed) URL is fixed (R12). | Pass | Pass |
| V. Specs first | This spec, plan and the tasks to follow. | Pass | Pass |

No violations, so Complexity Tracking is empty.

## Project Structure

### Documentation (this feature)

```text
specs/001-download-safety-gaps/
├── spec.md
├── plan.md              # This file
├── research.md          # Phase 0
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1
├── contracts/
│   ├── cli.md                    # exit status, -r checking, summary
│   └── identifier-resources.md   # minimumIdentifierPairs
├── checklists/requirements.md
└── tasks.md             # Phase 2 (/speckit-tasks)
```

### Source Code (repository root)

Paths under `src/main/java/org/reactome/` unless shown otherwise; **new** marks new files.

```text
Main.java                                  # exitStatusFor(args, run): parse args (exit 2 on a bad option, or on a download run without a whole-number releaseNumber), call RunCommand, exit 3 on an unexpected error (R18, FR-036)
utils/ConfigParser.java                    # releaseNumber from config.properties (FR-036)
run/RunCommand.java                        # new: -r check, downloads with waits between attempts, insertions, summary, status
run/ResourceFactory.java                   # new: finds a resource's retriever, processor and creator by name
run/RunReport.java                         # new: per-resource outcomes (thread-safe), summary, exit status
run/ResourceNames.java                     # new: validate -r names, case-only suggestion (US3)
run/IdentifierPairCheck.java               # new: count pairs, compare with minimum (US6)
retrievers/SingleRetriever.java            # gains writeLocalFile + LocalFileWriter, stale .part cleanup (US5); honours carried_over.txt (FR-034), writes downloaded.txt (FR-036)
utils/DownloadRecords.java                 # new: one parser for carried_over.txt and downloaded.txt (FR-034 to FR-036); a malformed downloaded.txt line ignored with a warning
retrievers/BasicFileRetriever.java         # private checkFileResponse (status, HTML) in transferResponseBody (US1); helper moved up
retrievers/UniProtMapperRetriever.java     # one writeLocalFile; curl --fail, timeouts, exit status, job ERROR/FAILED/ABORTED, results parsed (US5)
retrievers/SelfReferringUniProtRetriever.java  # one writeLocalFile, no append (US5)
resource/flybase/FlyBaseFileRetriever.java # listing fetch: status check (US1), timeouts (US5)
resource/pharostargets/, pharosligands/    # timeouts on the GraphQL requests (US5)
referencecreators/DatabaseIdentifierReferenceCreator.java, ReferenceSequenceReferenceCreator.java,
resource/otheridentifiers/OtherIdentifiersCreator.java, graphnodes/GraphNode.java  # consume and check write results (US2, R16)
graphdb/ReactomeGraphDatabase.java         # close session and driver before exit (US2, R16)
resource/cosmic/COSMICFileProcessor.java   # first gene name only (US4)
utils/SafeMessages.java                    # new: describeUrl, describeRedirect, describe(Throwable) (FR-017)
utils/zinc/ZincBasicFileRetriever.java     # keeps its own describeRedirect (host and path), built with SafeMessages.describeUrl
utils/ResourceJSONParser.java              # getMinimumIdentifierPairs(resourceName); htmlExpected per download
DownloadInfo.java                          # Downloadable.isHtmlExpected() (US1)
tools/IdentifierPairCounter.java           # new: print pair counts per resource, no insertion (US6)
src/main/resources/identifier-resources.json   # without the 6 listing-checking ZINC15 resources (before the next release); minimumIdentifierPairs per resource (US6)
resource/pharmacodb/PharmacoDBFileRetriever.java   # package-private constructor taking the downloadables, for its test (US2)
resource/flybase/FlyBaseFileRetriever.java   # package-private constructor taking the Downloadable, for its tests (US1, used by US5)
verifier/Verifier.java, verifier/TooSmallFile.java   # --previous_listing, --allow_decrease, exitStatusFor, files matched by path, bad listings fail, carried_over.txt checks, every file accounted for (FR-037) (US7, R20, FR-035)
verifier/Utils.java                        # S3 listing fallback removed (US7)
Jenkinsfile-Downloads                      # previous listing and carried_over.txt copied, ALLOWED_DECREASES parameter checked (US7); Config's releaseNumber checked against the release (FR-036)
README.md                                  # exit status, -r checking, minimums, the verifier, carry-over, the resource list

src/test/java/org/reactome/
├── MainTest.java                                      # new: exit status 3, and 2 for a bad option (R18)
├── referencecreators/WriteResultCheckTest.java        # new: write results consumed and checked (R16)
├── run/RunCommandTest.java, RunReportTest.java, ResourceNamesTest.java, IdentifierPairCheckTest.java, ResourceFactoryTest.java   # new
├── DownloadInfoTest.java                              # new: htmlExpected (shared files: existing utils/SharedLocalFileConfigurationTest)
├── tools/IdentifierPairCounterTest.java               # new
├── run/MinimumIdentifierPairsConfigurationTest.java   # new: every resource has a valid minimum
├── retrievers/BasicFileRetrieverResponseTest.java     # new: statuses, redirect, HTML; TruncatedChunkedResponseTest.java: cut-short chunked body
├── retrievers/SingleRetrieverWriteTest.java           # new: stale .part clean-up, permissions
├── retrievers/SingleRetrieverCarriedOverTest.java     # new: carried_over.txt (FR-034)
├── retrievers/SingleRetrieverDownloadRecordTest.java  # new: downloaded.txt, releaseNumber (FR-036)
├── resource/flybase/, pharostargets/, pharosligands/ # timeout tests; FlyBase listing status
├── resource/pharmacodb/PharmacoDBFileRetrieverTest.java   # new: a real two-file retriever against a local server (US1)
├── utils/zinc/ZincRetrieverConfigurationTest.java     # changed: 2 ZINC15 resources, not 8
├── retrievers/UniProtMapperRetrieverTest.java, SelfReferringUniProtRetrieverTest.java   # new
├── utils/SafeMessagesTest.java                        # new
├── resource/cosmic/COSMICFileProcessorTest.java       # extended
└── verifier/VerifierTest.java                         # new: missing, empty, more than 10% smaller, allowances, matched by path, bad listings, exit 2 (US7)
```

**Structure Decision**: single Maven module, as today. The run logic moves out of
`Main` into a new `org.reactome.run` package, so it can be tested without `System.exit`,
the network or a graph database. Retrievers and creators are still found by name, as
today, through a small factory that `RunCommand` takes as an argument and tests replace
with fakes.

## Delivery: pull requests in order

Each pull request ticks its tasks in `tasks.md` with its number, passes `mvn test`, and
gets the adversarial review in CLAUDE.md.

This design pull request, #44, merges after the constitution amendment, #54: its
carry-over design (FR-034 to FR-036) and its Constitution Check (principle I) rely on
constitution 0.2.0. If #54 is changed or refused, #44's carry-over parts change with it.

0. **ZINC15** (#38): remove the 6 resources that check listings, in a small pull
   request reverted when #38 is fixed; unless ZINC gives automated access, skip the
   other 2 for the next release (T022); and the download record (T082), then the
   verifier's check that every file is accounted for (T083), which merges only once every
   file in the current release's `downloads` folder was downloaded by a build that
   included T082.
   Before the next release: their missing files already stop it. Carry-over itself
   (T077, T078) comes after US2 (1), US7 (0b, whose T081 brings the record parser) and
   the constitution amendment (T079), and its use in a release also waits for US6a (5):
   before US2 a failed download still exits 0, so a bad carried-over file would pass
   unseen, and before US6a about 40 resources accept a file that maps nothing. Until all have merged, a resource that
   cannot be downloaded is skipped.
0b. **US7, the download verifier.** Independent of the rest; before the next release.
   Needs the verifier-size run (quickstart §2) before merging, and #52 merged first
   for its `Jenkinsfile-Downloads` change.
1. **US2, run report and exit status.** Adds `run/` (without the pair check), fixes the
   parallel-set race, waits between attempts, skips inserting a resource whose download
   failed, and keeps going after a failed insertion. Adds `SafeMessages` (R12), which the
   summary needs. Others build on it. It merges after the insertion job's `downloads`
   change (T023, R15).
2. **US1, shared download response check.** After 1, which brings `SafeMessages`. Needs
   the survey (quickstart §2, a download run of this build) before merging, so no
   resource served as HTML, or behind a redirect the JDK does not follow, starts
   stopping releases.
3. **US3, `-r` names.** Small, after 1 (it uses `RunCommand`).
4. **US5, whole-file writes, UniProt curl checks and timeouts.** After US1, whose
   FlyBase test constructor its timeout tests use (both change
   `FlyBaseFileRetriever.java`). Needs the live UniProt check (quickstart §4, step 4)
   before merging.
5. **US6a, central pair check (minimum 1 for all) and `IdentifierPairCounter`.** After 1.
6. **US6b, measured minimums.** After running the counter on a download run of a build
   with US5 (quickstart §2), and before the next release run: until then every minimum
   is 1 (spec, Edge Cases).
7. **US4, COSMIC primary name.** Any time; needs the graph-database checks in
   quickstart §3 for its description.

## Spec changes made after research

Found during research and made in the spec on 2026-12-24, with the user's agreement
(recorded under the spec's Clarifications):

- **FR-003 and US1 scenario 3**: a body ended only by closing the connection, with no
  length and no chunking, cannot be detected (R2). Narrow it to "whether the server
  announced its length or sent the body in chunks", and add an edge case that such a
  short body is caught only by the minimum pair count, and only when it lost more than
  about half its pairs.
- **FR-010**: state the current count, "4 attempts (once, then 3 retries)", which the
  log will also say (R5).
- **SC-008**: met by one central check tested once with fakes plus a test that every
  resource has a minimum (R10), rather than separate tests per resource.

## Changes after review

#44 was reviewed several times while in design (adversarial agent reviews and a
posted review). Each finding, the decision taken on it (the user's, where one was
needed) and the commit that dealt with it are in #44's description; the decisions
themselves are in the spec's Clarifications and in the documents above.

## Open issues this feature covers

| Issue | Covered by | Closed by this feature? |
|---|---|---|
| #26 failed or empty downloads reused or inserted | US2, US5, US6 | Yes |
| #29 download failures only logged | US2 | Yes |
| #30 partial UniProt files | US5 | Yes |
| #31 UniProt errors and timeouts | US5: curl and job status, results parsed, `failedIds` logged (R9); timeouts for UniProt, FlyBase and Pharos (R17). Replacing curl with an HTTP client is not done (R9). | Yes, noting curl stays |
| #32 error pages saved as files | US1: status, HTML refused, and `Accept: */*` instead of the header preferring HTML (T029). HGNC over `http://` is out of scope. | No: stays open for HGNC over `http://` |
| #33 Pharos paging truncation | Not covered | No |
| #34 retry loop: lost failures, attempt count, no backoff, typos retried | US2 (R4 race, FR-010 count, FR-029 waits), US3 (typos refused) | Yes |
| #35 COSMIC signed URL in messages | Already fixed by #20; SafeMessages guards the summary | Yes, citing #20 |
| #38 ZINC15 behind a CAPTCHA | Not fixed here: the 6 resources that check listings are removed until it is; for the other 2, ZINC has been asked for automated access, failing which the next release skips them (R15) | No: stays open; T008 and T070 comment |
| #42 one failed insertion stops the rest | FR-024, within one run only | No: the Jenkins insertion job still stops at a failed resource (R15); stays open, with a comment on what was done |

## Complexity Tracking

No constitution violations to justify.
