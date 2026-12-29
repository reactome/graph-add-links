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
  otherwise uses the old files or, as a last resort, skips them (R15, the user's
  choice).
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
  fails on a missing file, as today, and on a file more than 10% smaller than the same
  file in the previous release (a percentage the download job can change), matching
  files by their path in the listing. Today its size check never matches a file (R20).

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

The constitution is version 0.1.0 (draft).

| Principle | Check | Before research | After design |
|---|---|---|---|
| I. A wrong link is worse than a missing one | Error pages, cut-short bodies, partial files and files that map too little are refused; a resource that could not be refreshed is reported and not inserted in that run. | Pass (it is the feature's goal) | Pass, with stated limits: <ul><li>a body ended only by closing the connection can't be detected (R2), and an error answer that is neither HTML nor empty is caught only by the minimum pair count (US6), which notices only a loss of more than about half the pairs;</li><li>the principle's "type" check is now made for the shared download (HTML refused), but per-resource column checks stay partial;</li><li>Guide to Pharmacology and ZINC delete their old file before downloading (R3), deliberately.</li></ul> |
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
Main.java                                  # exitStatusFor(args, run): parse args (exit 2 on a bad option), call RunCommand, exit 3 on an unexpected error (R18)
run/RunCommand.java                        # new: -r check, downloads with waits between attempts, insertions, summary, status
run/ResourceFactory.java                   # new: finds a resource's retriever, processor and creator by name
run/RunReport.java                         # new: per-resource outcomes (thread-safe), summary, exit status
run/ResourceNames.java                     # new: validate -r names, case-only suggestion (US3)
run/IdentifierPairCheck.java               # new: count pairs, compare with minimum (US6)
retrievers/SingleRetriever.java            # gains writeLocalFile + LocalFileWriter, stale .part cleanup (US5)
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
verifier/Verifier.java, verifier/TooSmallFile.java   # --max_decrease_percent, files matched by path, bad listings fail (US7, R20)
Jenkinsfile-Downloads                      # MAX_DECREASE_PERCENT parameter passed to the verifier (US7)
README.md                                  # exit status, -r checking, minimums, the verifier, ZINC15 old files, the resource list

src/test/java/org/reactome/
├── MainTest.java                                      # new: exit status 3, and 2 for a bad option (R18)
├── referencecreators/WriteResultCheckTest.java        # new: write results consumed and checked (R16)
├── run/RunCommandTest.java, RunReportTest.java, ResourceNamesTest.java, IdentifierPairCheckTest.java, ResourceFactoryTest.java   # new
├── DownloadInfoTest.java                              # new: htmlExpected (shared files: existing utils/SharedLocalFileConfigurationTest)
├── tools/IdentifierPairCounterTest.java               # new
├── run/MinimumIdentifierPairsConfigurationTest.java   # new: every resource has a valid minimum
├── retrievers/BasicFileRetrieverResponseTest.java     # new: statuses, redirect, HTML; TruncatedChunkedResponseTest.java: cut-short chunked body
├── retrievers/SingleRetrieverWriteTest.java           # new: stale .part clean-up, permissions
├── resource/flybase/, pharostargets/, pharosligands/ # timeout tests; FlyBase listing status
├── resource/pharmacodb/PharmacoDBFileRetrieverTest.java   # new: a real two-file retriever against a local server (US1)
├── utils/zinc/ZincRetrieverConfigurationTest.java     # changed: 2 ZINC15 resources, not 8
├── retrievers/UniProtMapperRetrieverTest.java, SelfReferringUniProtRetrieverTest.java   # new
├── utils/SafeMessagesTest.java                        # new
├── resource/cosmic/COSMICFileProcessorTest.java       # extended
└── verifier/VerifierTest.java                         # new: missing, more than 10% smaller, matched by path, bad listings (US7)
```

**Structure Decision**: single Maven module, as today. The run logic moves out of
`Main` into a new `org.reactome.run` package, so it can be tested without `System.exit`,
the network or a graph database. Retrievers and creators are still found by name, as
today, through a small factory that `RunCommand` takes as an argument and tests replace
with fakes.

## Delivery: pull requests in order

Each pull request ticks its tasks in `tasks.md` with its number, passes `mvn test`, and
gets the adversarial review in CLAUDE.md.

0. **ZINC15** (#38): remove the 6 resources that check listings, in a small pull
   request reverted when #38 is fixed; and, unless ZINC gives automated access, try and
   document the old-file route for the other 2 (T022). Before the next release: their
   missing files already stop it.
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

## Changes made after the adversarial review of #44

Recorded in the spec's Clarifications (session 2026-12-25) and in #44's description.
The two decisions were the user's: a failed download stops the release (R15), and the
shared download refuses HTML (R1). Added: FR-025 to FR-028, R15 to R18. Corrected:
which processors already refuse an empty map (R10), COSMIC's signed URL is already
redacted (R12), Pharos does not use the shared download (R3), the freshness rule, and
`-l`'s exact header (contracts/cli.md).

## Changes made after the second review of #44

A fresh review of the spec at `bec3cfb` (findings in #44's description). The user's two
decisions: accept that the ZINC15 resources (#38) stop the release (R15), and wait
between download attempts (FR-029, R19). Added: FR-029, FR-030 (UniProt results that
do not parse, R9), R19, and tasks for both, for the FlyBase and Pharos timeouts, for
shared files' configuration, and for exit status 3 in `Main`. Corrected: the
ComplexPortal SARS (#45) failure is at insertion, not download; the FlyBase listing
gets no HTML refusal (R3); the minimum pair count catches a cut-short body only when
it lost more than about half its pairs (R2); recovery steps (R15); the freshness rule's
wording; this table.

## Changes made after the third review of #44

A fresh review of the spec at `bbbf41c` (findings in #44's description). The user's
decisions: download the ZINC15 files by hand until #38 is resolved (R15); retry a
failed UniProt batch inside the download (R9, FR-030); record that the pair check does
not see identifiers that match nothing in the graph, rewording SC-009, for spec 002;
and document the recovery when a resource is refused at insertion (R15,
contracts/cli.md). Also: the survey is now a download run of the US1 build
(quickstart §2); the live checks no longer run the production Jenkins jobs, and step
3 back-dates its file; how to show a test fails when its class is new (quickstart §1);
the minimums are measured on the previous release's archive; exit 2 for a bad option;
a message for a repeated `-r` name; FR-026 says what a read timeout bounds; the shared
files are 15, already checked by an existing test (task dropped); the FlyBase test
seam; outcomes keyed by resource and stage (R4); stale line numbers.

## Changes made after the fourth review of #44

A fresh review of the spec at `e1d9c04` (findings in #44's description). The user's
decisions: remove the 6 ZINC15 resources that check listings until #38 is fixed,
because the last of them in the insertion order could never be skipped; and
`downloadDirectory` is `downloads`, while what makes the insertion job's tarball is
not known (R15, a task before US2; answered on 2026-12-27, below). Also: safeguards for files put in place by hand
(a live trial, recorded checksums, fresh downloads listed in the summary, measured
minimums); minimums measured on a build with US5; UniProt waits measured by the clock
with shorter request limits; US5 after US1; tests that pass on today's code marked as
guards or given cases that fail today; recovery when the refused resource is last, and
what lowering a minimum mid-release takes; `exitStatusFor` takes the arguments; the
repeated-name message with unknown names; survey and live-check details.

## Change made on 2026-12-27

The user answered the open question about the insertion job's files: nothing creates
`addlinks-downloads-v<release>.tar.gz`; it is a holdover from the old insertion job.
`Jenkinsfile-Insertion` is changed in its own pull request (#52, branch
`insertion-downloads-folder`, task T023) to copy the download job's files from S3 into
its workspace's `downloads` folder, the `downloadDirectory` in its `Config` file,
afresh on every run, a resumed one included, keeping only the files the download
job's last run listed (from #52's review), and its archive stage sets
`addlinksFolder` to `downloads`. The recovery in R15 and contracts/cli.md is rewritten
to match, and the fifth review's notes on T023 are applied (tasks.md).

## Change made on 2026-12-28

A review of #44 (finding H1) found the spec left out the download verifier that
`Jenkinsfile-Downloads` runs after every download (R20). Checked against the code: it
fails on a missing file, but its size check never matches a file, because it looks
files up by bare name while the listing names them `downloads/<path>`. The user's
decisions: the verifier fails on a missing file or one more than 10% smaller than in
the previous release, by default (new User Story 7); and for ZincTarget and
ZincSubstances, the release team has asked ZINC for automated access, failing which
the release uses the old files or, as a last resort, skips them, instead of
downloading them by hand. US2's story text now says what it adds beyond the verifier,
and the ZINC15 work (T022 moved to Phase 2b) is due before the next release rather
than before US2.

From the same review (finding H2), the user decided what happens when a resource's
download keeps failing at release time: after fixing a moved URL or waiting out a
short outage, the release manager carries over the last good file from an earlier
release, or skips the resource if no release has it, and records it (spec, Assumptions,
"A download that keeps failing"; T077 documents it in the README).

Finding M1: recovery option (c) said to upload a good file to S3 by hand, which #52's
listing check refuses. The user's decision: a good file goes through the download
job instead (restore the listed files from S3, replace the refused resource's files,
run the job again), so it is verified and listed (R15, contracts/cli.md).

Finding M3 (process): the fifth review's notes, parked in tasks.md, are applied and
the notes section removed (T028 labelled US1 and its previous copies back-dated; T014
and T018's fresh-file timing; each redirect hop in the quickstart's hand check; the
UniProt batch timing in R9 and R17; the parallel-work and MVP sections; R15's ZINC
line number). The periodic review and the CLAUDE.md sentence it made stale move to
their own pull request, so this one changes only `specs/`.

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
| #38 ZINC15 behind a CAPTCHA | Not fixed here: the 6 resources that check listings are removed until it is; for the other 2, ZINC has been asked for automated access, failing which the release uses old files or skips them (R15) | No: stays open; T008 and T070 comment |
| #42 one failed insertion stops the rest | FR-024, within one run only | No: the Jenkins insertion job still stops at a failed resource (R15); stays open, with a comment on what was done |

## Complexity Tracking

No constitution violations to justify.
