---

description: "Tasks for 001: close download and linking safety gaps"
---

# Tasks: Close download and linking safety gaps

**Input**: Design documents from `specs/001-download-safety-gaps/`

**Prerequisites**: [plan.md](./plan.md), [spec.md](./spec.md), [research.md](./research.md),
[data-model.md](./data-model.md), [contracts/](./contracts/), [quickstart.md](./quickstart.md)

**Tests**: required. Constitution III, CLAUDE.md and SC-006 ask for unit tests with
every change, each seen to fail without it. In each story the test tasks come first:
write them, watch them fail without the change, then implement. A test that only fails
to compile proves nothing: quickstart §1 says how to see each kind fail (a seam added
first in a commit that changes no behaviour, or the new class broken on purpose), and
the pull request says which was used.

**Organization**: one phase per user story. Phases follow the delivery order in
plan.md rather than strict priority, because User Story 2's run report is what the
other stories report their failures through. Each phase is one pull request, except
User Story 6, which is two.

**Keeping this file current** (CLAUDE.md): the pull request that completes a task ticks
it here and adds its PR number, e.g. `- [x] T018 … (#31)`, in the same pull request.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an unfinished task)
- **[Story]**: the user story in spec.md (US1–US6)
- Paths: main code under `src/main/java/org/reactome/`, tests under
  `src/test/java/org/reactome/`, written out in full below.

---

## Phase 1: Setup

**Purpose**: put the design in front of the team, and do the review CLAUDE.md says is due.

- [x] T001 Open a pull request from branch `001-download-safety-gaps` with only `specs/001-download-safety-gaps/` (spec, plan, research, data model, contracts, quickstart, this file), for the team to review the design before any code; the pull request also carries the periodic review record (T002) and a one-sentence CLAUDE.md fix that review made due (#44)
- [x] T002 Run the periodic review that CLAUDE.md says is due with the next pull request (no file in `docs/reviews/` yet), and record it in `docs/reviews/2026-12-24-<area>.md`; turn findings into issues or tasks here (#44; issues #45–#49, and #50 for spec 002)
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
- [ ] T008 [P] [US2] Write `src/test/java/org/reactome/run/RunCommandTest.java` with fake retriever and creator factories (no network, no graph database): a resource that always fails is tried 4 times, logged "attempt n of 4" (FR-010), named in the summary, exit 1; one that fails once then succeeds gives exit 0 and the retry is logged; with `-d -i`, a resource whose download failed is `NOT_RUN` and the others are inserted (FR-008); an insertion that throws is recorded and the next resource is still inserted (FR-024); an insertion failure alone gives exit 1
- [ ] T009 [US2] Add to `src/test/java/org/reactome/run/RunCommandTest.java`, with a fake wait that records what it is asked for (FR-029, research R19): a resource that always fails is waited for 1, 5 and 15 minutes in that order before attempts 2, 3 and 4; a resource that succeeded is never waited for; each wait is logged with the resources it is for; and the production wait list is exactly 1, 5 and 15 minutes. Each attempt's log line passes through `SafeMessages.describe` (a failing URL with a query string does not appear in the log)
- [ ] T010 [P] [US2] Write `src/test/java/org/reactome/MainTest.java`: `Main.exitStatusFor` returns the run's status, 3 for a run that throws, with the exception logged, and 2 for an option JCommander does not accept (research R18)
- [ ] T011 [P] [US2] Write `src/test/java/org/reactome/run/ResourceFactoryTest.java`: for every resource in `identifier-resources.json`, the retriever, processor and creator class names resolve to classes that exist, with the constructors `Main` uses today (including the PharmacoDB, OMIM, CTDGene, EnsEMBL and OtherIdentifiers cases); nothing is constructed that reads the network or a graph database
- [ ] T012 [US2] Add to `src/test/java/org/reactome/run/RunCommandTest.java`: a resource whose retriever throws after its first file is `FAILED` as a whole and not inserted (spec Edge Cases: several files); and write `src/test/java/org/reactome/resource/pharmacodb/PharmacoDBFileRetrieverTest.java`, with a local server through a package-private constructor taking the downloadables (add it), that the real two-file retriever fails when its second file answers 500 and leaves that file's previous copy unchanged
- [ ] T013 [P] [US2] Write `src/test/java/org/reactome/referencecreators/WriteResultCheckTest.java` with the mocked session in `src/test/java/org/reactome/graphdb/MockGraphDatabaseSession.java`: each write the creators send (`DatabaseIdentifierReferenceCreator`, `ReferenceSequenceReferenceCreator`, `OtherIdentifiersCreator`, `GraphNode.insertNode`) has its result consumed, and a write that fails throws from that creator, not from the next query (FR-028, research R16)

### Implementation for User Story 2

- [ ] T014 [US2] Implement `src/main/java/org/reactome/run/RunReport.java`: thread-safe outcomes (`ConcurrentHashMap`, research R4) per `data-model.md` Resource outcome (stage, status, attempts, reason) and Run report (summary, exit status), so T007 passes
- [ ] T015 [US2] Add `src/main/java/org/reactome/run/ResourceFactory.java`: finds a resource's retriever, processor and creator by name, moving the reflection and the special cases (PharmacoDB, OMIM, CTDGene, EnsEMBL, OtherIdentifiers) out of `src/main/java/org/reactome/Main.java` unchanged in behaviour, so T011 passes
- [ ] T016 [US2] Implement `src/main/java/org/reactome/run/RunCommand.java`: downloads in parallel with 4 attempts (research R5) and, before each retry, the wait from the list it is given (research R19), recording each attempt in `RunReport` and logging it through `SafeMessages.describe`; insertions one resource at a time, skipping any whose download failed in this run and recording any exception without stopping (FR-024); returns the exit status per `contracts/cli.md` "Exit status" (0 or 1); so T008, T009 and T012 pass
- [ ] T017 [US2] In `src/main/java/org/reactome/referencecreators/DatabaseIdentifierReferenceCreator.java`, `src/main/java/org/reactome/referencecreators/ReferenceSequenceReferenceCreator.java`, `src/main/java/org/reactome/resource/otheridentifiers/OtherIdentifiersCreator.java` and `src/main/java/org/reactome/graphnodes/GraphNode.java`, call `consume()` on every write result; add a close method to `src/main/java/org/reactome/graphdb/ReactomeGraphDatabase.java` that `RunCommand` calls before returning; so T013 passes
- [ ] T018 [US2] Reduce `src/main/java/org/reactome/Main.java` to parsing arguments, calling `RunCommand`, logging the summary and calling `System.exit` with its status; remove the `LinkedHashSet` retry code. Add `static int exitStatusFor(Callable<Integer>)`, which parses the arguments, returns 2 on a JCommander `ParameterException`, and logs any exception `RunCommand` did not handle and returns 3 (research R18, contracts/cli.md "Exit status"), so T010 passes
- [ ] T019 [US2] Document the exit statuses, the waits between attempts and the summary in `README.md`
- [ ] T020 [US2] Document in `README.md` how the release team, until #38 is resolved, downloads `zinc_uniprot_ortholog.txt` and `zinc_uniprot_ortholog.csv` from ZINC15 by hand and puts them in the download job's download directory before each download run, and that 6 ZINC15 resources will still fail at insertion and are skipped (spec Assumptions, "Release pipeline"; research R15); say the same in the US2 pull request's description, and comment it on #38

**Checkpoint**: a run with any failed resource exits 1 and says which; T007, T008, T009, T010, T012, T013 seen failing on the old code (T011 guards the move and may pass at once).

---

## Phase 4: User Story 1 - A failed download never replaces the last good file (Priority: P1)

**Goal**: the shared download refuses any answer but 200, including an unfollowed redirect, and a body cut short; the previous file stays.

**Independent Test**: against a local test server, answer with each failure kind; the existing file is unchanged and the download fails (quickstart §1, row 1).

### Tests for User Story 1 ⚠️ (write first, see them fail)

- [ ] T021 [P] [US1] Write `src/test/java/org/reactome/retrievers/BasicFileRetrieverResponseTest.java` with a local `com.sun.net.httpserver.HttpServer`: 404 and 500 fail (already true, guarded here); 204 fails; an `http`→`https` 301 fails with the status and the target host only, no path or query (FR-002); each leaves an existing file byte for byte and no `.part` file; with no previous file, none is created; a 200 is saved byte for byte; a 503 failure is an `HttpStatusException`; a 200 with `Content-Type: text/html` fails, and the same answer succeeds for a download whose entry has `htmlExpected` (FR-025); the request sends `Accept: */*`
- [ ] T022 [P] [US1] Add to `src/test/java/org/reactome/DownloadInfoTest.java` (new): a download entry with `"htmlExpected": true` gives `isHtmlExpected()` true, and one without it gives false, per `data-model.md` Resource.downloads[].htmlExpected
- [ ] T023 [P] [US1] Write `src/test/java/org/reactome/retrievers/TruncatedChunkedResponseTest.java` with a raw `java.net.ServerSocket` server that sends a chunked 200 and closes inside a chunk, and one that closes before the final zero-length chunk: the download fails and the existing file is unchanged (research R2; this proves the JDK behaviour the plan relies on)
- [ ] T024 [US1] Add to `src/test/java/org/reactome/retrievers/BasicFileRetrieverResponseTest.java` a body shorter than its `Content-Length` whose URL has a query string: the failure message has no query string (research R12)

### Implementation for User Story 1

- [ ] T025 [US1] Add a private `checkFileResponse` (not `checkResponse`, which ZINC and GtoPdb already declare privately) at the start of `transferResponseBody` in `src/main/java/org/reactome/retrievers/BasicFileRetriever.java`: any status but 200 throws `HttpStatusException`; a 3xx message uses `SafeMessages.describeRedirect` (host only); and refuses a `Content-Type` containing `html` unless `getDownloadable().isHtmlExpected()`; `downloadFile` sends `Accept: */*` instead of the header that prefers `text/html` (research R1, #32); so T021 passes
- [ ] T026 [US1] Add `isHtmlExpected()` to `DownloadInfo.Downloadable` in `src/main/java/org/reactome/DownloadInfo.java`, reading `data-model.md` Resource.downloads[].htmlExpected (default false), so T022 passes
- [ ] T027 [US1] Before merging, run the survey in quickstart §2 (a download run of this build) on the release server; set `"htmlExpected": true` in `src/main/resources/identifier-resources.json` for each download whose real file is served as HTML, on every entry sharing its `localName` (the existing `src/test/java/org/reactome/utils/SharedLocalFileConfigurationTest.java` checks they agree), and fix any URL the new status check refuses; paste the refusals and what was done in the pull request
- [ ] T028 [US1] Change the "Incomplete download of" message in `src/main/java/org/reactome/retrievers/BasicFileRetriever.java` to use `SafeMessages.describeUrl`, so T024 passes
- [ ] T029 [US1] Give the listing fetch in `src/main/java/org/reactome/resource/flybase/FlyBaseFileRetriever.java` (it reads the body itself with `URL.openStream()`, line 85, research R3) the same status check but not the HTML refusal (the listing is an HTML page; research R3), with a test in `src/test/java/org/reactome/resource/flybase/FlyBaseFileRetrieverTest.java` that an error status fails and an HTML listing does not; add the seam that test needs, a package-private `FlyBaseFileRetriever` constructor taking the `Downloadable` (today it hard-codes `new DownloadInfo("FlyBase")`, and `RegexNameBasicFileRetriever` is private)
- [ ] T030 [US1] Run the existing COSMIC, Pharos, GtoPdb, ZINC and authentication retriever tests to confirm their own status handling still works with T025 (`mvn test`)

**Checkpoint**: no failure kind in User Story 1 changes an existing file (SC-001); T021–T024 seen failing on the old code (T023 may already pass: say so in the pull request).

---

## Phase 5: User Story 3 - An unknown resource name is refused up front (Priority: P2)

**Goal**: an unknown `-r` name stops the run before anything happens, lists the valid names and suggests a case-only match.

**Independent Test**: run with `-r COMSIC` and `-r COSMIC,Nope`; nothing runs, the message names the unknown names and lists the valid ones, exit status 2 (quickstart §1, row 3).

### Tests for User Story 3 ⚠️ (write first, see them fail)

- [ ] T031 [P] [US3] Write `src/test/java/org/reactome/run/ResourceNamesTest.java`: names checked exactly against `data-model.md` Resource.name (case-sensitive, not trimmed); `COMSIC`, `""` and `" HGNC"` unknown; `cosmic` unknown with "did you mean COSMIC?"; a mix of known and unknown refused as a whole; message format per `contracts/cli.md` "`-r` names"; `HGNC,HGNC` refused with "Repeated resource name(s): HGNC" (FR-027, contracts/cli.md)
- [ ] T032 [P] [US3] Add to `src/test/java/org/reactome/run/RunCommandTest.java`: an unknown `-r` name returns exit status 2 with no retriever, processor or creator called, and the configuration file is not read

### Implementation for User Story 3

- [ ] T033 [US3] Implement `src/main/java/org/reactome/run/ResourceNames.java`: match each name per `data-model.md` Resource.name against the keys of `identifier-resources.json`, and build the message with the `-l` list; refuse a name given more than once (FR-027); so T031 passes
- [ ] T034 [US3] Call `ResourceNames` first in `src/main/java/org/reactome/run/RunCommand.java`, before `ConfigParser` is set, returning 2 on unknown names, so T032 passes
- [ ] T035 [US3] Document `-r` checking and exit status 2 in `README.md` and in the usage text in `src/main/java/org/reactome/Main.java`

**Checkpoint**: SC-004 holds; T031, T032 seen failing on the old code.

---

## Phase 6: User Story 5 - Every download is written in full or not at all (Priority: P1)

**Goal**: every retriever writes through a temporary file moved into place; the UniProt mapping fails on any `curl` failure instead of writing a short file.

**Independent Test**: make each download that writes its own file fail part way; the previous file is unchanged, no partial file is read, and a rerun downloads again (quickstart §1, row 5).

### Tests for User Story 5 ⚠️ (write first, see them fail)

- [ ] T036 [P] [US5] Write `src/test/java/org/reactome/retrievers/UniProtMapperRetrieverTest.java` (graph database and curl replaced by test seams, research R9): a batch failing after earlier batches succeeded leaves the previous file unchanged and creates none if there was none; a curl non-zero exit fails the download; a job status `ERROR` or `FAILED` fails at once without waiting; a full success writes the header and every pair; a job status `NEW` keeps polling, and `FAILED` and `ABORTED` fail at once like `ERROR`; a results answer of 200 that is an error message, an HTML page or empty fails the download (FR-030), while `failedIds` are logged with their count and do not; a batch that fails once and then succeeds is resubmitted and the download succeeds, and one that fails 4 times fails it; every curl command line carries `--connect-timeout` and `--max-time` (research R9, R17)
- [ ] T037 [P] [US5] Write `src/test/java/org/reactome/retrievers/SelfReferringUniProtRetrieverTest.java`: two successive refreshes leave the file with each accession once (no appending, research R8); a failure part way leaves the previous file
- [ ] T038 [P] [US5] Write `src/test/java/org/reactome/retrievers/SingleRetrieverWriteTest.java`: a stale `<localName>.<UUID>.part` from a killed run is removed before writing; `<localName>.x.part`, and `<otherName>.<UUID>.part` where `otherName` starts with `localName.`, are not; and the written file keeps umask permissions (FR-020, `data-model.md` Download)
- [ ] T039 [P] [US5] Write tests in `src/test/java/org/reactome/resource/flybase/FlyBaseFileRetrieverTest.java`, `src/test/java/org/reactome/resource/pharostargets/PharosTargetsFileRetrieverTest.java` and `src/test/java/org/reactome/resource/pharosligands/PharosLigandsFileRetrieverTest.java` with a local server that accepts the connection and never answers, timeouts set to one second (FlyBase through the constructor T029 adds): the FlyBase listing fetch and both Pharos requests fail after their read timeout (FR-026, research R17)

### Implementation for User Story 5

- [ ] T040 [US5] Move `writeLocalFile` and `LocalFileWriter` from `src/main/java/org/reactome/retrievers/BasicFileRetriever.java` to `src/main/java/org/reactome/retrievers/SingleRetriever.java` unchanged, and add the stale `.part` clean-up for the same target, matching only `<localName>.<UUID>.part` exactly per `data-model.md` Download, so T038 passes
- [ ] T041 [US5] Rewrite `downloadFile` in `src/main/java/org/reactome/retrievers/SelfReferringUniProtRetriever.java` to write all lines in one `writeLocalFile` call, so T037 passes
- [ ] T042 [US5] Rewrite `downloadFile` in `src/main/java/org/reactome/retrievers/UniProtMapperRetriever.java` to collect every batch, then write header and pairs in one `writeLocalFile` call; run curl with `--fail --show-error`, check every process's exit status, fail on job status `ERROR`, `FAILED` or `ABORTED` and keep polling on any other, parse each results answer with org.json and fail the batch unless it is an object with a `results` array, log `failedIds` with their count, and resubmit a failed batch up to 3 times after 10, 30 and 90 seconds, the waits being a list tests set to zero (FR-030, research R9), and add `--connect-timeout 120 --max-time 600` to each curl call (research R9, R17); add the seams T036 needs; so T036 passes
- [ ] T043 [US5] Check that `isFileZeroSize` in `src/main/java/org/reactome/retrievers/UniProtMapperRetriever.java` still reads the same file as `getLocalFilePath()` and that the 2-day rule re-downloads after a failure (FR-019); fix and test if not
- [ ] T044 [US5] Set two-minute connect and read timeouts on the FlyBase listing fetch in `src/main/java/org/reactome/resource/flybase/FlyBaseFileRetriever.java` and on the GraphQL requests in `src/main/java/org/reactome/resource/pharostargets/PharosTargetsFileRetriever.java` and `src/main/java/org/reactome/resource/pharosligands/PharosLigandsFileRetriever.java` (research R17), as fields the tests can set, so T039 passes
- [ ] T045 [US5] Before merging, run quickstart §4 step 4 (a live UniProt-mapped download) and record the result in the pull request

**Checkpoint**: SC-007 holds; T036–T039 seen failing on the old code.

---

## Phase 7: User Story 6 - A file that maps nothing, or far too little, is refused (Priority: P2)

**Goal**: every resource's processed file must map at least its minimum number of identifier pairs, or nothing is inserted for it and the run fails.

**Independent Test**: a fake processor mapping 0 pairs, or fewer than the minimum, is refused with the count and minimum, nothing is inserted, and the other resources still are (quickstart §1, row 6).

### US6a: the check (minimum 1 for every resource) and the counter: one pull request

#### Tests ⚠️ (write first, see them fail)

- [ ] T046 [P] [US6] Write `src/test/java/org/reactome/run/IdentifierPairCheckTest.java`: pair count per `data-model.md` Identifier pair count (sum of set sizes; for OtherIdentifiers, over species); 0 refused as "maps nothing" (FR-021); 1 below minimum refused with count and minimum (FR-022); exactly the minimum accepted; message names the resource and its local files per `contracts/cli.md` "Insert step"
- [ ] T047 [P] [US6] Write `src/test/java/org/reactome/run/MinimumIdentifierPairsConfigurationTest.java`: every resource in `src/main/resources/identifier-resources.json` has `data-model.md` Resource.minimumIdentifierPairs as an integer of at least 1; a parsed entry without it, or with 0, is a configuration error
- [ ] T048 [P] [US6] Add to `src/test/java/org/reactome/run/RunCommandTest.java`: a resource refused by the pair check gets status `FAILED`, its creator is never made, the next resource is inserted, and the exit status is 1 (FR-023)
- [ ] T049 [P] [US6] Write `src/test/java/org/reactome/tools/IdentifierPairCounterTest.java` with fake processors: prints one `resource<TAB>pairs` line per resource, with the count per `data-model.md` Identifier pair count, makes no creator and inserts nothing, and reports a processor that throws without stopping the rest

#### Implementation

- [ ] T050 [US6] Add `getMinimumIdentifierPairs(String resourceName)` to `src/main/java/org/reactome/utils/ResourceJSONParser.java`, failing on a missing or invalid value per `data-model.md` Resource.minimumIdentifierPairs (never a default)
- [ ] T051 [US6] Implement `src/main/java/org/reactome/run/IdentifierPairCheck.java`, counting pairs per `data-model.md` Identifier pair count and refusing per its outcome table (research R10), so T046 passes
- [ ] T052 [US6] Call `IdentifierPairCheck` in `src/main/java/org/reactome/run/RunCommand.java` after the processor's map is built and before the creator is made, recording a refusal as `FAILED`, so T048 passes
- [ ] T053 [US6] Add `"minimumIdentifierPairs": 1` to every resource in `src/main/resources/identifier-resources.json`, so T047 passes
- [ ] T054 [US6] Implement `src/main/java/org/reactome/tools/IdentifierPairCounter.java`: runs each resource's processor through `ResourceFactory` on the files already downloaded and prints `resource<TAB>pairs`, inserting nothing (research R11, quickstart §2), so T049 passes
- [ ] T055 [US6] Document `minimumIdentifierPairs` and how to set it in `README.md`, per `contracts/identifier-resources.md`

### US6b: measured minimums: a second pull request

- [ ] T056 [US6] Run `IdentifierPairCounter` on the release server on the previous release's archived downloads, against that release's graph database (quickstart §2), and keep its output for the pull request
- [ ] T057 [US6] Set each resource's `minimumIdentifierPairs` in `src/main/resources/identifier-resources.json` to about half its measured count, rounded down to two significant figures (`data-model.md` Resource.minimumIdentifierPairs; contracts/identifier-resources.md "Setting it"); paste the counts and the values in the pull request; a ZINC resource the counter cannot process (ZINC15 behind its CAPTCHA, #38) keeps minimum 1, with the reason in the pull request (research R11)

**Checkpoint**: SC-008 holds; T046–T049 seen failing on the old code.

---

## Phase 8: User Story 4 - COSMIC links match on the primary gene name only (Priority: P3)

**Goal**: a human protein is linked to COSMIC only through its first (official) gene name.

**Independent Test**: process a small COSMIC genes file against fake proteins whose primary names and synonyms are known; only primary-name matches are linked (quickstart §1, row 4).

### Tests for User Story 4 ⚠️ (write first, see them fail)

- [ ] T058 [P] [US4] Extend `src/test/java/org/reactome/resource/cosmic/COSMICFileProcessorTest.java`, through a seam that receives each ReferenceGeneProduct's own ordered gene names (not the flattened `mapUniProtIdentifiersToCosmicGeneNames`, research R13), with spec US4 acceptance scenarios 1–5: primary-name match linked to that name only; synonym-only match not linked (TADA2A with synonym ADA2); no gene names not linked; two ReferenceGeneProducts on one accession each contribute their primary name; nothing matching is refused as today (FR-015)

### Implementation for User Story 4

- [ ] T059 [US4] Change `src/main/java/org/reactome/resource/cosmic/COSMICFileProcessor.java` (lines 45–49, research R13) to take only the first gene name of each ReferenceGeneProduct, skipping those with none, and add the seam T058 uses, so T058 passes
- [ ] T060 [US4] Run the quickstart §3 checks against the current release's graph database (first gene name is the official symbol; accessions checked against UniProt first) and count the accession–symbol pairs removed and added on the same COSMIC file, with a sample of each, for the pull request (FR-016, SC-005)

**Checkpoint**: no COSMIC link is made through a synonym; T058 seen failing on the old code.

---

## Phase 9: Polish and cross-cutting

- [ ] T061 [P] Check that `README.md` and the comments in `src/main/resources/identifier-resources.json` claim no more than the code does (CLAUDE.md review checklist)
- [ ] T062 Once US1 has merged, update the "Not yet true everywhere" note under principle I in `.specify/memory/constitution.md`: the shared download now checks the status and refuses HTML, but per-resource column checks are still partial; bump the version (PATCH) as its Governance section says
- [ ] T063 Open a follow-up issue for minimums per file or species in resources with several files (spec Edge Cases; research R11), and one for the limits left to spec 002 (research R16: static caches across resources in one JVM, the shared graph session used from parallel downloads; spec Edge Cases: pairs whose identifiers match nothing in the graph), or add them to #50
- [ ] T064 Run the quickstart §4 live checks on the release server and record which ran in the last story's pull request
- [ ] T065 After the first release run with these changes, confirm no resource was inserted from a file below its minimum (SC-009), compare each resource's link count with the previous release (this is what catches pairs that match nothing in the graph), and open an issue for any that dropped by more than half, and for any skipped resource (contracts/cli.md, recovery)
- [ ] T066 Close the issues this feature covers, as the plan's "Open issues this feature covers" table says (#26, #29, #30, #31, #34, #35), each with a comment listing the pull requests that delivered it; comment on #32 and #42 with what was done and what stays open

---

## Dependencies and execution order

### Phase dependencies

- **Setup (Phase 1)**: none. T001 and T002 can run at once.
- **Foundational (Phase 2)**: none; blocks US1 and US2 (they use `SafeMessages`).
- **US2 (Phase 3)**: after Phase 2. Blocks US3 and US6, which change `RunCommand`.
- **US1 (Phase 4)**: after US2, whose pull request brings Phase 2 (`SafeMessages`). T027 (the content-type survey) before merging.
- **US3 (Phase 5)**: after US2.
- **US5 (Phase 6)**: independent of every other story; T040 touches `BasicFileRetriever.java`, as T025 and T028 do, so merge US1 first or expect a small conflict.
- **US6 (Phase 7)**: after US2 (T052 uses `RunCommand`, T054 uses `ResourceFactory`). US6b after US6a has merged and been run on the release server.
- **US4 (Phase 8)**: independent; any time.
- **Polish (Phase 9)**: T061 with each pull request; T062 after US1 has merged; T063 any time; T064–T066 at the end.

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
Together: T007 RunReportTest.java, T008 (then T009 and T012) RunCommandTest.java, T010 MainTest.java, T011 ResourceFactoryTest.java, T013 WriteResultCheckTest.java.
Then:     T014 RunReport → T015 ResourceFactory → T016 RunCommand → T017 write results → T018 Main → T019 README → T020 README: ZINC15 by hand.
```

## Parallel example: User Story 5

```text
Together: T036 UniProtMapperRetrieverTest, T037 SelfReferringUniProtRetrieverTest, T038 stale .part test, T039 timeout tests.
Then:     T040 (move writeLocalFile) → T041 and T042 (different files; once T040 is done, they can be done together) → T043 → T044 timeouts → T045 live UniProt check.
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
