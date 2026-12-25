---

description: "Tasks for 001: close download and linking safety gaps"
---

# Tasks: Close download and linking safety gaps

**Input**: Design documents from `specs/001-download-safety-gaps/`

**Prerequisites**: [plan.md](./plan.md), [spec.md](./spec.md), [research.md](./research.md),
[data-model.md](./data-model.md), [contracts/](./contracts/), [quickstart.md](./quickstart.md)

**Tests**: required. Constitution III, CLAUDE.md and SC-006 ask for unit tests with
every change, each seen to fail without it. In each story the test tasks come first:
write them, run them against `main`'s code and watch them fail, then implement.

**Organization**: one phase per user story. Phases follow the delivery order in
plan.md rather than strict priority, because User Story 2's run report is what the
other stories report their failures through. Each phase is one pull request, except
User Story 6, which is two.

**Keeping this file current** (CLAUDE.md): the pull request that completes a task ticks
it here and adds its PR number, e.g. `- [x] T016 … (#31)`, in the same pull request.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an unfinished task)
- **[Story]**: the user story in spec.md (US1–US6)
- Paths: main code under `src/main/java/org/reactome/`, tests under
  `src/test/java/org/reactome/`, written out in full below.

---

## Phase 1: Setup

**Purpose**: put the design in front of the team, and do the review CLAUDE.md says is due.

- [x] T001 Open a pull request from branch `001-download-safety-gaps` with only `specs/001-download-safety-gaps/` (spec, plan, research, data model, contracts, quickstart, this file), for the team to review the design before any code (#44)
- [x] T002 Run the periodic review that CLAUDE.md says is due with the next pull request (no file in `docs/reviews/` yet), and record it in `docs/reviews/2026-12-24-<area>.md`; turn findings into issues or tasks here (#44; issues #45–#49)
- [x] T003 Confirm the baseline: run `mvn test` on the branch and note the test count in the T001 pull request (#44)

---

## Phase 2: Foundational (blocking prerequisites)

**Purpose**: the redaction helper that both the download checks (US1) and the run summary (US2) need (research R12, FR-017).

**⚠️ CRITICAL**: finish before US1 and US2. It ships in the US2 pull request.

- [ ] T004 Write `src/test/java/org/reactome/utils/SafeMessagesTest.java`: `describeUrl` gives host and path only; `describeRedirect` gives the redirect target's host only (FR-002); `describe(Throwable)` removes query strings and user info from every URL in the message and its causes (a signed-URL example and a `user:pass@` example), and handles a cause cycle
- [ ] T005 Implement `src/main/java/org/reactome/utils/SafeMessages.java` (`describeUrl(URL)`, `describeRedirect(HttpURLConnection)`, `describe(Throwable)`) so T004 passes
- [ ] T006 In `src/main/java/org/reactome/utils/zinc/ZincBasicFileRetriever.java`, build the target in ZINC's own `describeRedirect` with `SafeMessages.describeUrl`, so URLs are cut down in one place; ZINC's messages stay host and path, as today (existing ZINC tests still pass)

**Checkpoint**: `mvn test` passes; nothing user-visible has changed yet.

---

## Phase 3: User Story 2 - A failed refresh is reported and fails the run (Priority: P1) 🎯 MVP

**Goal**: one summary of every resource that failed, exit status 1 on any failure, no insertion from a file the run failed to refresh, and no lost failures under parallel downloads.

**Independent Test**: run the download step for two resources where one always fails; the other is downloaded, the summary names the failed one with its reason, and the exit status is 1 (quickstart §1, row 2).

### Tests for User Story 2 ⚠️ (write first, see them fail)

- [ ] T007 [P] [US2] Write `src/test/java/org/reactome/run/RunReportTest.java`: outcomes per `data-model.md` Resource outcome.stage, .status (`SUCCEEDED`, `FAILED`, `NOT_RUN`), .attempts and .reason; summary format per `contracts/cli.md` "Final summary"; exit status per `data-model.md` Run report (1 on any `FAILED` or `NOT_RUN`, else 0); reasons pass through `SafeMessages.describe`; many threads recording failures at once, repeated 100 times, lose none (SC-003, FR-009)
- [ ] T008 [P] [US2] Write `src/test/java/org/reactome/run/RunCommandTest.java` with fake retriever and creator factories (no network, no graph database): a resource that always fails is tried 4 times, logged "attempt n of 4" (FR-010), named in the summary, exit 1; one that fails once then succeeds gives exit 0 and the retry is logged; with `-d -i`, a resource whose download failed is `NOT_RUN` and the others are inserted (FR-008); an insertion that throws is recorded and the next resource is still inserted (FR-024); an insertion failure alone gives exit 1 Also: an exception the run does not handle gives exit status 3 (research R18).
- [ ] T009 [P] [US2] Write `src/test/java/org/reactome/run/ResourceFactoryTest.java`: for every resource in `identifier-resources.json`, the retriever, processor and creator class names resolve to classes that exist, with the constructors `Main` uses today (including the PharmacoDB, OMIM, CTDGene, EnsEMBL and OtherIdentifiers cases); nothing is constructed that reads the network or a graph database
- [ ] T010 [P] [US2] Add to `src/test/java/org/reactome/run/RunCommandTest.java`: a resource with two downloads, the second failing, is `FAILED` as a whole and not inserted, and its first file is not counted as success (spec Edge Cases: several files)
- [ ] T011 [P] [US2] Write `src/test/java/org/reactome/referencecreators/WriteResultCheckTest.java` with the mocked session in `src/test/java/org/reactome/graphdb/MockGraphDatabaseSession.java`: each write the creators send (`DatabaseIdentifierReferenceCreator`, `ReferenceSequenceReferenceCreator`, `OtherIdentifiersCreator`, `GraphNode.insertNode`) has its result consumed, and a write that fails throws from that creator, not from the next query (FR-028, research R16)

### Implementation for User Story 2

- [ ] T012 [US2] Implement `src/main/java/org/reactome/run/RunReport.java`: thread-safe outcomes (`ConcurrentHashMap`, research R4) per `data-model.md` Resource outcome (stage, status, attempts, reason) and Run report (summary, exit status), so T007 passes
- [ ] T013 [US2] Add `src/main/java/org/reactome/run/ResourceFactory.java`: finds a resource's retriever, processor and creator by name, moving the reflection and the special cases (PharmacoDB, OMIM, CTDGene, EnsEMBL, OtherIdentifiers) out of `src/main/java/org/reactome/Main.java` unchanged in behaviour, so T009 passes
- [ ] T014 [US2] Implement `src/main/java/org/reactome/run/RunCommand.java`: downloads in parallel with 4 attempts (research R5), recording each in `RunReport`; insertions one resource at a time, skipping any whose download failed in this run and recording any exception without stopping (FR-024); returns the exit status per `contracts/cli.md` "Exit status" (0 or 1); so T008 and T010 pass
- [ ] T015 [US2] In `src/main/java/org/reactome/referencecreators/DatabaseIdentifierReferenceCreator.java`, `src/main/java/org/reactome/referencecreators/ReferenceSequenceReferenceCreator.java`, `src/main/java/org/reactome/resource/otheridentifiers/OtherIdentifiersCreator.java` and `src/main/java/org/reactome/graphnodes/GraphNode.java`, call `consume()` on every write result; add a close method to `src/main/java/org/reactome/graphdb/ReactomeGraphDatabase.java` that `RunCommand` calls before returning; so T011 passes
- [ ] T016 [US2] Reduce `src/main/java/org/reactome/Main.java` to parsing arguments, calling `RunCommand`, logging the summary and calling `System.exit` with its status; remove the `LinkedHashSet` retry code Catch any exception `RunCommand` did not handle, log it and exit 3 (research R18, contracts/cli.md "Exit status").
- [ ] T017 [US2] Document the exit statuses and the summary in `README.md`

**Checkpoint**: a run with any failed resource exits 1 and says which; T007, T008, T010, T011 seen failing on the old code (T009 guards the move and may pass at once).

---

## Phase 4: User Story 1 - A failed download never replaces the last good file (Priority: P1)

**Goal**: the shared download refuses any answer but 200, including an unfollowed redirect, and a body cut short; the previous file stays.

**Independent Test**: against a local test server, answer with each failure kind; the existing file is unchanged and the download fails (quickstart §1, row 1).

### Tests for User Story 1 ⚠️ (write first, see them fail)

- [ ] T018 [P] [US1] Write `src/test/java/org/reactome/retrievers/BasicFileRetrieverResponseTest.java` with a local `com.sun.net.httpserver.HttpServer`: 404 and 500 fail (already true, guarded here); 204 fails; an `http`→`https` 301 fails with the status and the target host only, no path or query (FR-002); each leaves an existing file byte for byte and no `.part` file; with no previous file, none is created; a 200 is saved byte for byte; a 503 failure is an `HttpStatusException`; a 200 with `Content-Type: text/html` fails, and the same answer succeeds for a download whose entry has `htmlExpected` (FR-025); the request sends `Accept: */*`
- [ ] T019 [P] [US1] Add to `src/test/java/org/reactome/DownloadInfoTest.java` (new): a download entry with `"htmlExpected": true` gives `isHtmlExpected()` true, and one without it gives false, per `data-model.md` Resource.downloads[].htmlExpected
- [ ] T020 [P] [US1] Write `src/test/java/org/reactome/retrievers/TruncatedChunkedResponseTest.java` with a raw `java.net.ServerSocket` server that sends a chunked 200 and closes inside a chunk, and one that closes before the final zero-length chunk: the download fails and the existing file is unchanged (research R2; this proves the JDK behaviour the plan relies on)
- [ ] T021 [P] [US1] Add to `src/test/java/org/reactome/retrievers/BasicFileRetrieverResponseTest.java` a body shorter than its `Content-Length` whose URL has a query string: the failure message has no query string (research R12)

### Implementation for User Story 1

- [ ] T022 [US1] Add a private `checkFileResponse` (not `checkResponse`, which ZINC and GtoPdb already declare privately) at the start of `transferResponseBody` in `src/main/java/org/reactome/retrievers/BasicFileRetriever.java`: any status but 200 throws `HttpStatusException`; a 3xx message uses `SafeMessages.describeRedirect` (host only); so T018 passes It also refuses a `Content-Type` containing `html` unless `getDownloadable().isHtmlExpected()`, and `downloadFile` sends `Accept: */*` instead of the header that prefers `text/html` (research R1, #32).
- [ ] T023 [US1] Add `isHtmlExpected()` to `DownloadInfo.Downloadable` in `src/main/java/org/reactome/DownloadInfo.java`, reading `data-model.md` Resource.downloads[].htmlExpected (default false), so T019 passes
- [ ] T024 [US1] Before merging, run the content-type survey in quickstart §2 on the release server and set `"htmlExpected": true` in `src/main/resources/identifier-resources.json` for each download whose real file is served as HTML (none expected); paste the survey in the pull request
- [ ] T025 [US1] Change the "Incomplete download of" message in `src/main/java/org/reactome/retrievers/BasicFileRetriever.java` to use `SafeMessages.describeUrl`, so T021 passes
- [ ] T026 [US1] Give the listing fetch in `src/main/java/org/reactome/resource/flybase/FlyBaseFileRetriever.java` (it reads the body itself with `URL.openStream()`, line 85, research R3) the same status check, with a test in `src/test/java/org/reactome/resource/flybase/FlyBaseFileRetrieverTest.java`
- [ ] T027 [US1] Run the existing COSMIC, Pharos, GtoPdb, ZINC and authentication retriever tests to confirm their own status handling still works with T022 (`mvn test`)

**Checkpoint**: no failure kind in User Story 1 changes an existing file (SC-001); T018–T021 seen failing on the old code (T020 may already pass: say so in the pull request).

---

## Phase 5: User Story 3 - An unknown resource name is refused up front (Priority: P2)

**Goal**: an unknown `-r` name stops the run before anything happens, lists the valid names and suggests a case-only match.

**Independent Test**: run with `-r COMSIC` and `-r COSMIC,Nope`; nothing runs, the message names the unknown names and lists the valid ones, exit status 2 (quickstart §1, row 3).

### Tests for User Story 3 ⚠️ (write first, see them fail)

- [ ] T028 [P] [US3] Write `src/test/java/org/reactome/run/ResourceNamesTest.java`: names checked exactly against `data-model.md` Resource.name (case-sensitive, not trimmed); `COMSIC`, `""` and `" HGNC"` unknown; `cosmic` unknown with "did you mean COSMIC?"; a mix of known and unknown refused as a whole; message format per `contracts/cli.md` "`-r` names" `HGNC,HGNC` refused as a repeated name (FR-027).
- [ ] T029 [P] [US3] Add to `src/test/java/org/reactome/run/RunCommandTest.java`: an unknown `-r` name returns exit status 2 with no retriever, processor or creator called, and the configuration file is not read

### Implementation for User Story 3

- [ ] T030 [US3] Implement `src/main/java/org/reactome/run/ResourceNames.java`: match each name per `data-model.md` Resource.name against the keys of `identifier-resources.json`, and build the message with the `-l` list, so T028 passes Refuse a name given more than once (FR-027).
- [ ] T031 [US3] Call `ResourceNames` first in `src/main/java/org/reactome/run/RunCommand.java`, before `ConfigParser` is set, returning 2 on unknown names, so T029 passes
- [ ] T032 [US3] Document `-r` checking and exit status 2 in `README.md` and in the usage text in `src/main/java/org/reactome/Main.java`

**Checkpoint**: SC-004 holds; T028, T029 seen failing on the old code.

---

## Phase 6: User Story 5 - Every download is written in full or not at all (Priority: P1)

**Goal**: every retriever writes through a temporary file moved into place; the UniProt mapping fails on any `curl` failure instead of writing a short file.

**Independent Test**: make each download that writes its own file fail part way; the previous file is unchanged, no partial file is read, and a rerun downloads again (quickstart §1, row 5).

### Tests for User Story 5 ⚠️ (write first, see them fail)

- [ ] T033 [P] [US5] Write `src/test/java/org/reactome/retrievers/UniProtMapperRetrieverTest.java` (graph database and curl replaced by test seams, research R9): a batch failing after earlier batches succeeded leaves the previous file unchanged and creates none if there was none; a curl non-zero exit fails the download; a job status `ERROR` or `FAILED` fails at once without waiting; a full success writes the header and every pair Also: a job status `NEW` keeps polling, `FAILED` and `ABORTED` fail at once like `ERROR`, and every curl command line carries `--connect-timeout` and `--max-time` (research R9, R17).
- [ ] T034 [P] [US5] Write `src/test/java/org/reactome/retrievers/SelfReferringUniProtRetrieverTest.java`: two successive refreshes leave the file with each accession once (no appending, research R8); a failure part way leaves the previous file
- [ ] T035 [P] [US5] Write `src/test/java/org/reactome/retrievers/SingleRetrieverWriteTest.java`: a stale `<localName>.<UUID>.part` from a killed run is removed before writing; `<localName>.x.part`, and `<otherName>.<UUID>.part` where `otherName` starts with `localName.`, are not; and the written file keeps umask permissions (FR-020, `data-model.md` Download)
- [ ] T036 [P] [US5] Write tests in `src/test/java/org/reactome/resource/flybase/FlyBaseFileRetrieverTest.java` and `src/test/java/org/reactome/resource/pharostargets/PharosTargetsFileRetrieverTest.java` with a local server that accepts the connection and never answers: the FlyBase listing fetch and the Pharos request fail after their read timeout (FR-026)

### Implementation for User Story 5

- [ ] T037 [US5] Move `writeLocalFile` and `LocalFileWriter` from `src/main/java/org/reactome/retrievers/BasicFileRetriever.java` to `src/main/java/org/reactome/retrievers/SingleRetriever.java` unchanged, and add the stale `.part` clean-up for the same target, matching only `<localName>.<UUID>.part` exactly per `data-model.md` Download, so T035 passes
- [ ] T038 [US5] Rewrite `downloadFile` in `src/main/java/org/reactome/retrievers/SelfReferringUniProtRetriever.java` to write all lines in one `writeLocalFile` call, so T034 passes
- [ ] T039 [US5] Rewrite `downloadFile` in `src/main/java/org/reactome/retrievers/UniProtMapperRetriever.java` to collect every batch, then write header and pairs in one `writeLocalFile` call; run curl with `--fail --show-error`, check every process's exit status, fail on job status `ERROR`, `FAILED` or `ABORTED` and keep polling on any other, and add `--connect-timeout 120 --max-time 600` to each curl call (research R9, R17); add the seams T033 needs; so T033 passes
- [ ] T040 [US5] Check that `isFileZeroSize` in `src/main/java/org/reactome/retrievers/UniProtMapperRetriever.java` still reads the same file as `getLocalFilePath()` and that the 2-day rule re-downloads after a failure (FR-019); fix and test if not
- [ ] T041 [US5] Set two-minute connect and read timeouts on the FlyBase listing fetch in `src/main/java/org/reactome/resource/flybase/FlyBaseFileRetriever.java` and on the GraphQL requests in `src/main/java/org/reactome/resource/pharostargets/PharosTargetsFileRetriever.java` and `src/main/java/org/reactome/resource/pharosligands/PharosLigandsFileRetriever.java` (research R17), so T036 passes
- [ ] T042 [US5] Before merging, run quickstart §4 step 4 (a live UniProt-mapped download) and record the result in the pull request

**Checkpoint**: SC-007 holds; T033–T036 seen failing on the old code.

---

## Phase 7: User Story 6 - A file that maps nothing, or far too little, is refused (Priority: P2)

**Goal**: every resource's processed file must map at least its minimum number of identifier pairs, or nothing is inserted for it and the run fails.

**Independent Test**: a fake processor mapping 0 pairs, or fewer than the minimum, is refused with the count and minimum, nothing is inserted, and the other resources still are (quickstart §1, row 6).

### US6a: the check (minimum 1 for every resource) and the counter: one pull request

#### Tests ⚠️ (write first, see them fail)

- [ ] T043 [P] [US6] Write `src/test/java/org/reactome/run/IdentifierPairCheckTest.java`: pair count per `data-model.md` Identifier pair count (sum of set sizes; for OtherIdentifiers, over species); 0 refused as "maps nothing" (FR-021); 1 below minimum refused with count and minimum (FR-022); exactly the minimum accepted; message names the resource and its local files per `contracts/cli.md` "Insert step"
- [ ] T044 [P] [US6] Write `src/test/java/org/reactome/run/MinimumIdentifierPairsConfigurationTest.java`: every resource in `src/main/resources/identifier-resources.json` has `data-model.md` Resource.minimumIdentifierPairs as an integer of at least 1; a parsed entry without it, or with 0, is a configuration error
- [ ] T045 [P] [US6] Add to `src/test/java/org/reactome/run/RunCommandTest.java`: a resource refused by the pair check gets status `FAILED`, its creator is never made, the next resource is inserted, and the exit status is 1 (FR-023)
- [ ] T046 [P] [US6] Write `src/test/java/org/reactome/tools/IdentifierPairCounterTest.java` with fake processors: prints one `resource<TAB>pairs` line per resource, with the count per `data-model.md` Identifier pair count, makes no creator and inserts nothing, and reports a processor that throws without stopping the rest

#### Implementation

- [ ] T047 [US6] Add `getMinimumIdentifierPairs(String resourceName)` to `src/main/java/org/reactome/utils/ResourceJSONParser.java`, failing on a missing or invalid value per `data-model.md` Resource.minimumIdentifierPairs (never a default)
- [ ] T048 [US6] Implement `src/main/java/org/reactome/run/IdentifierPairCheck.java`, counting pairs per `data-model.md` Identifier pair count and refusing per its outcome table (research R10), so T043 passes
- [ ] T049 [US6] Call `IdentifierPairCheck` in `src/main/java/org/reactome/run/RunCommand.java` after the processor's map is built and before the creator is made, recording a refusal as `FAILED`, so T045 passes
- [ ] T050 [US6] Add `"minimumIdentifierPairs": 1` to every resource in `src/main/resources/identifier-resources.json`, so T044 passes
- [ ] T051 [US6] Implement `src/main/java/org/reactome/tools/IdentifierPairCounter.java`: runs each resource's processor through `ResourceFactory` on the files already downloaded and prints `resource<TAB>pairs`, inserting nothing (research R11, quickstart §2), so T046 passes
- [ ] T052 [US6] Document `minimumIdentifierPairs` and how to set it in `README.md`, per `contracts/identifier-resources.md`

### US6b: measured minimums: a second pull request

- [ ] T053 [US6] Run `IdentifierPairCounter` on the release server after a download run (quickstart §2) and keep its output for the pull request
- [ ] T054 [US6] Set each resource's `minimumIdentifierPairs` in `src/main/resources/identifier-resources.json` to about half its measured count, rounded down to two significant figures (`data-model.md` Resource.minimumIdentifierPairs; contracts/identifier-resources.md "Setting it"); paste the counts and the values in the pull request A ZINC resource the counter cannot process (ZINC15 behind its CAPTCHA, #38) keeps minimum 1, with the reason in the pull request (research R11).

**Checkpoint**: SC-008 holds; T043–T046 seen failing on the old code.

---

## Phase 8: User Story 4 - COSMIC links match on the primary gene name only (Priority: P3)

**Goal**: a human protein is linked to COSMIC only through its first (official) gene name.

**Independent Test**: process a small COSMIC genes file against fake proteins whose primary names and synonyms are known; only primary-name matches are linked (quickstart §1, row 4).

### Tests for User Story 4 ⚠️ (write first, see them fail)

- [ ] T055 [P] [US4] Extend `src/test/java/org/reactome/resource/cosmic/COSMICFileProcessorTest.java`, through a seam that receives each ReferenceGeneProduct's own ordered gene names (not the flattened `mapUniProtIdentifiersToCosmicGeneNames`, research R13), with spec US4 acceptance scenarios 1–5: primary-name match linked to that name only; synonym-only match not linked (TADA2A with synonym ADA2); no gene names not linked; two ReferenceGeneProducts on one accession each contribute their primary name; nothing matching is refused as today (FR-015)

### Implementation for User Story 4

- [ ] T056 [US4] Change `src/main/java/org/reactome/resource/cosmic/COSMICFileProcessor.java` (lines 44–48, research R13) to take only the first gene name of each ReferenceGeneProduct, skipping those with none, so T055 passes Add the seam T055 uses.
- [ ] T057 [US4] Run the quickstart §3 checks against the current release's graph database (first gene name is the official symbol; accessions checked against UniProt first) and count the accession–symbol pairs removed and added on the same COSMIC file, with a sample of each, for the pull request (FR-016, SC-005)

**Checkpoint**: no COSMIC link is made through a synonym; T055 seen failing on the old code.

---

## Phase 9: Polish and cross-cutting

- [ ] T058 [P] Check that `README.md` and the comments in `src/main/resources/identifier-resources.json` claim no more than the code does (CLAUDE.md review checklist)
- [ ] T059 Once US1 has merged, update the "Not yet true everywhere" note under principle I in `.specify/memory/constitution.md`: the shared download now checks the status and refuses HTML, but per-resource column checks are still partial; bump the version (PATCH) as its Governance section says
- [ ] T060 Open a follow-up issue for minimums per file or species in resources with several files (spec Edge Cases; research R11)
- [ ] T061 Run the quickstart §4 live checks on the release server and record which ran in the last story's pull request
- [ ] T062 After the first release run with these changes, confirm no resource was inserted with zero links (SC-009), compare each resource's link count with the previous release, and open an issue for any that dropped by more than half
- [ ] T063 Close the issues this feature covers, as the plan's "Open issues this feature covers" table says (#26, #29, #30, #31, #35, #42), each with a comment listing the pull requests that delivered it; comment on #32 and #34 with what was done and what stays open

---

## Dependencies and execution order

### Phase dependencies

- **Setup (Phase 1)**: none. T001 and T002 can run at once.
- **Foundational (Phase 2)**: none; blocks US1 and US2 (they use `SafeMessages`).
- **US2 (Phase 3)**: after Phase 2. Blocks US3 and US6, which change `RunCommand`.
- **US1 (Phase 4)**: after US2, whose pull request brings Phase 2 (`SafeMessages`). T024 (the content-type survey) before merging.
- **US3 (Phase 5)**: after US2.
- **US5 (Phase 6)**: independent of every other story; T037 touches `BasicFileRetriever.java`, as T022 and T025 do, so merge US1 first or expect a small conflict.
- **US6 (Phase 7)**: after US2 (T049 uses `RunCommand`, T051 uses `ResourceFactory`). US6b after US6a has merged and been run on the release server.
- **US4 (Phase 8)**: independent; any time.
- **Polish (Phase 9)**: T058 with each pull request; T059 after US1 has merged; T060 with the review fixes; T061–T063 at the end.

### Within each story

Tests first, seen failing; then the main code; then documentation. A task that says
"so Txxx passes" depends on that test task.

### Parallel opportunities

- T001, T002 (Setup).
- T004 with any US4 or US5 work.
- Within each story, every task marked [P] (the test tasks) can be written at once.
- Whole stories in parallel after Phase 2 and US2: US1, US3, US5, US4 by different people; US6 after US2.

## Parallel example: User Story 2

```text
Together: T007 RunReportTest.java, T008 and T010 RunCommandTest.java, T009 ResourceFactoryTest.java, T011 WriteResultCheckTest.java.
Then:     T012 RunReport → T013 ResourceFactory → T014 RunCommand → T015 write results → T016 Main → T017 README.
```

## Parallel example: User Story 5

```text
Together: T033 UniProtMapperRetrieverTest, T034 SelfReferringUniProtRetrieverTest, T035 stale .part test, T036 timeout tests.
Then:     T037 (move writeLocalFile) → T038 and T039 (different files, can run together) → T040 → T041 timeouts → T042 live UniProt check.
```

## Implementation strategy

### MVP: User Story 2

Phase 1, Phase 2, then User Story 2: from then on a failed download or insertion fails
the run and is named in the summary, which is what Jenkins needs to stop a bad release.
Stop and check it on the release server (quickstart §4, step 3) before going on.

### Incremental delivery

1. US2 (with `SafeMessages`): failures are visible.
2. US1: error pages and unfollowed redirects can no longer become files.
3. US3: typos in `-r` stop at once.
4. US5: UniProt-derived files are written whole, and curl failures are caught.
5. US6a, then US6b: files that map nothing or too little are refused.
6. US4: COSMIC links lose their synonym matches.

Each step is one pull request that ticks its tasks here with its number, passes
`mvn test`, says what was tried live, and gets the adversarial review in CLAUDE.md
before merging.
