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
it here and adds its PR number, e.g. `- [x] T020 … (#31)`, in the same pull request.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an unfinished task)
- **[Story]**: the user story in spec.md (US1–US7)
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

## Phase 2b: ZINC15 until #38 is fixed (before the next release)

**Purpose**: the ZINC15 files cannot be downloaded behind its CAPTCHA (#38), so they are
missing and the download verifier already stops the release (research R20). The 6
ZINC15 resources that check each listing while processing would also fail every
insertion, and the last of them cannot be skipped in the insertion job (research R15).
T007 and T008 are their own small pull request, reverted when #38 is fixed. T022 (moved
here from US2 on 2026-12-28) covers ZincTarget and ZincSubstances while the release
team waits to hear from ZINC about automated access. Both before the next release.

- [ ] T007 Remove ZincBiogenic, ZincFDAApproved, ZincInvestigational, ZincMetabolites, ZincPredictionsPurchasable and ZincWorldDrugs from `src/main/resources/identifier-resources.json`, keeping their classes; change the count in `src/test/java/org/reactome/utils/zinc/ZincRetrieverConfigurationTest.java` from 8 to 2; where `src/test/java/org/reactome/utils/zinc/ZincFileProcessorHelperTest.java` or `ZincBasicFileRetrieverTest.java` read one of them from the configuration, give them that entry another way; remove them from the resource list in `README.md`, with a note pointing at #38; `mvn test` passes
- [ ] T008 Comment on #38 with what was removed, why (research R15), that the release team has asked ZINC for automated access (an API key or an FTP server), and that restoring them is reverting this pull request once ZINC15 can be downloaded without a CAPTCHA
- [ ] T022 Unless ZINC has given automated access by then: before the next release's download run, try once the old-file route (quickstart §2, "ZINC15 old files") and record the result in the pull request; then document in `README.md` how, until #38 is fixed, the release team either puts the old `zinc_uniprot_ortholog.txt` and `zinc_uniprot_ortholog.csv` (the last good copies, from an earlier release's S3 `add_links/downloads/data/` folder) in the download job's `downloads` folder before each download run and records in the release notes the release they came from and each file's size and SHA-256, or, as a last resort, removes ZincTarget and ZincSubstances from `src/main/resources/identifier-resources.json` in a reviewed pull request for that release (spec Assumptions, "ZINC15"; research R15); say the same in the pull request's description. If ZINC gives automated access first, replace this task with one that uses it
- [ ] T077 Document in `README.md`, with T022 (or on its own if ZINC gives automated access first), what the release manager does when a download keeps failing in the Jenkins download job: fix a moved URL or format in a reviewed pull request; rerun after a short outage; otherwise carry over the last good copy of each failed file from the newest release's S3 folder that has it, or, if none has it, skip the resource for that release in a reviewed pull request; and what to record in the release notes and the issue to open (spec Assumptions, "A download that keeps failing"; contracts/cli.md, "Download step"). ZINC15's route (T022) is this procedure applied to two resources

---

## Phase 3: User Story 2 - A failed refresh is reported and fails the run (Priority: P1) 🎯 MVP

**Goal**: one summary of every resource that failed, exit status 1 on any failure, no insertion from a file the run failed to refresh, and no lost failures under parallel downloads.

**Independent Test**: run the download step for two resources where one always fails; the other is downloaded, the summary names the failed one with its reason, and the exit status is 1 (quickstart §1, row 2).

### Tests for User Story 2 ⚠️ (write first, see them fail)

- [ ] T009 [P] [US2] Write `src/test/java/org/reactome/run/RunReportTest.java`: outcomes per `data-model.md` Resource outcome.stage, .status (`SUCCEEDED`, `FAILED`, `NOT_RUN`), .attempts, .reason and .freshFiles; summary format, including "Not downloaded, file fresh", per `contracts/cli.md` "Final summary", with a run where every resource succeeded but one file was fresh (the first line and the fresh list) and one where every resource succeeded and none was fresh (the first line only); exit status per `data-model.md` Run report (1 on any `FAILED` or `NOT_RUN`, else 0); reasons pass through `SafeMessages.describe`; many threads recording failures at once, repeated 100 times, lose none (SC-003, FR-009)
- [ ] T010 [P] [US2] Write `src/test/java/org/reactome/run/RunCommandTest.java` with fake retriever and creator factories (no network, no graph database): a resource that always fails is tried 4 times, logged "attempt n of 4" (FR-010), named in the summary, exit 1; one that fails once then succeeds gives exit 0 and the retry is logged; with `-d -i`, a resource whose download failed is `NOT_RUN` and the others are inserted (FR-008); an insertion that throws is recorded and the next resource is still inserted (FR-024); an insertion failure alone gives exit 1
- [ ] T011 [US2] Add to `src/test/java/org/reactome/run/RunCommandTest.java`, with a fake wait that records what it is asked for (FR-029, research R19): a resource that always fails is waited for 1, 5 and 15 minutes in that order before attempts 2, 3 and 4; a resource that succeeded is never waited for; each wait is logged with the resources it is for; and the production wait list is exactly 1, 5 and 15 minutes. Each attempt's log line passes through `SafeMessages.describe` (a failing URL with a query string does not appear in the log)
- [ ] T012 [P] [US2] Write `src/test/java/org/reactome/MainTest.java`: `Main.exitStatusFor(String[] args, ToIntFunction<Main> run)` returns the run's status for good arguments; 2 for real arguments JCommander refuses (`--nope`), with the usage text on standard error and the run never called; 3 for a run that throws, with the exception logged (research R18)
- [ ] T013 [P] [US2] Write `src/test/java/org/reactome/run/ResourceFactoryTest.java`: for every resource in `identifier-resources.json`, the retriever, processor and creator class names resolve to classes that exist, with the constructors `Main` uses today (including the PharmacoDB, OMIM, CTDGene, EnsEMBL and OtherIdentifiers cases); nothing is constructed that reads the network or a graph database
- [ ] T014 [US2] Add to `src/test/java/org/reactome/run/RunCommandTest.java`: a resource whose retriever throws after its first file is `FAILED` as a whole and not inserted (spec Edge Cases: several files); a resource whose existing file a successful download leaves unchanged is listed in `freshFiles`, and one whose file it rewrites is not (FR-006)
- [ ] T015 [P] [US2] Write `src/test/java/org/reactome/referencecreators/WriteResultCheckTest.java` with the mocked session in `src/test/java/org/reactome/graphdb/MockGraphDatabaseSession.java`: each write the creators send (`DatabaseIdentifierReferenceCreator`, `ReferenceSequenceReferenceCreator`, `OtherIdentifiersCreator`, `GraphNode.insertNode`) has its result consumed, and a write that fails throws from that creator, not from the next query (FR-028, research R16)

### Implementation for User Story 2

- [ ] T016 [US2] Implement `src/main/java/org/reactome/run/RunReport.java`: thread-safe outcomes (`ConcurrentHashMap`, research R4) per `data-model.md` Resource outcome (stage, status, attempts, reason, freshFiles) and Run report (summary, exit status), so T009 passes
- [ ] T017 [US2] Add `src/main/java/org/reactome/run/ResourceFactory.java`: finds a resource's retriever, processor and creator by name, moving the reflection and the special cases (PharmacoDB, OMIM, CTDGene, EnsEMBL, OtherIdentifiers) out of `src/main/java/org/reactome/Main.java` unchanged in behaviour, so T013 passes
- [ ] T018 [US2] Implement `src/main/java/org/reactome/run/RunCommand.java`: downloads in parallel with 4 attempts (research R5) and, before each retry, the wait from the list it is given (research R19), recording each attempt in `RunReport` and logging it through `SafeMessages.describe`, and recording as `freshFiles` each of the resource's local files that existed before a successful download and whose modification time it did not change; insertions one resource at a time, skipping any whose download failed in this run and recording any exception without stopping (FR-024); returns the exit status per `contracts/cli.md` "Exit status" (0 or 1); so T010, T011 and T014 pass
- [ ] T019 [US2] In `src/main/java/org/reactome/referencecreators/DatabaseIdentifierReferenceCreator.java`, `src/main/java/org/reactome/referencecreators/ReferenceSequenceReferenceCreator.java`, `src/main/java/org/reactome/resource/otheridentifiers/OtherIdentifiersCreator.java` and `src/main/java/org/reactome/graphnodes/GraphNode.java`, call `consume()` on every write result; add a close method to `src/main/java/org/reactome/graphdb/ReactomeGraphDatabase.java` that `RunCommand` calls before returning; so T015 passes
- [ ] T020 [US2] Reduce `src/main/java/org/reactome/Main.java` to parsing arguments, calling `RunCommand`, logging the summary and calling `System.exit` with its status; remove the `LinkedHashSet` retry code. Add `static int exitStatusFor(String[] args, ToIntFunction<Main> run)`, which parses the arguments with JCommander, returns 2 on a `ParameterException` after printing the usage text to standard error, and logs any exception the run did not handle and returns 3 (research R18, contracts/cli.md "Exit status"), so T012 passes
- [ ] T021 [US2] Document the exit statuses, the waits between attempts and the summary in `README.md`
- [ ] T023 [US2] Before merging, check that the `Jenkinsfile-Insertion` pull request #52 (branch `insertion-downloads-folder`) has merged: it copies the download job's files from S3 into the insertion workspace's `downloads` folder, the `downloadDirectory` in its `Config` file, afresh on every run, keeps only the files the download job's last run listed and fails before any graph backup if one is missing or has another size, and deletes the folder in its archive stage (`addlinksFolder`), replacing the `addlinks-downloads-v<release>.tar.gz` that nothing creates (research R15; recovery in contracts/cli.md). US2 does not merge while the insertion job reads anything other than the files this release's download job uploaded. Tick this with that pull request's number

**Checkpoint**: a run with any failed resource exits 1 and says which; T009, T010, T011, T012, T014, T015 seen failing on the old code (T013 guards the move and may pass at once).

---

## Phase 4: User Story 1 - A failed download never replaces the last good file (Priority: P1)

**Goal**: the shared download refuses any answer but 200, including an unfollowed redirect, and a body cut short; the previous file stays.

**Independent Test**: against a local test server, answer with each failure kind; the existing file is unchanged and the download fails (quickstart §1, row 1).

### Tests for User Story 1 ⚠️ (write first, see them fail)

- [ ] T024 [P] [US1] Write `src/test/java/org/reactome/retrievers/BasicFileRetrieverResponseTest.java` with a local `com.sun.net.httpserver.HttpServer`: 404 and 500 fail (already true, guarded here); 204 fails; an `http`→`https` 301 fails with the status and the target host only, no path or query (FR-002); each leaves an existing file byte for byte and no `.part` file; with no previous file, none is created; a 200 is saved byte for byte; a 503 failure is an `HttpStatusException`; a 200 with `Content-Type: text/html` fails, and the same answer succeeds for a download whose entry has `htmlExpected` (FR-025); the request sends `Accept: */*`
- [ ] T025 [P] [US1] Add to `src/test/java/org/reactome/DownloadInfoTest.java` (new): a download entry with `"htmlExpected": true` gives `isHtmlExpected()` true, and one without it gives false, per `data-model.md` Resource.downloads[].htmlExpected
- [ ] T026 [P] [US1] Write `src/test/java/org/reactome/retrievers/TruncatedChunkedResponseTest.java` with a raw `java.net.ServerSocket` server that sends a chunked 200 and closes inside a chunk, and one that closes before the final zero-length chunk: the download fails and the existing file is unchanged (research R2; this proves the JDK behaviour the plan relies on)
- [ ] T027 [US1] Add to `src/test/java/org/reactome/retrievers/BasicFileRetrieverResponseTest.java` a body shorter than its `Content-Length` whose URL has a query string: the failure message has no query string (research R12)

- [ ] T028 [P] [US1] Write `src/test/java/org/reactome/resource/pharmacodb/PharmacoDBFileRetrieverTest.java`, with a local server through a package-private `PharmacoDBFileRetriever` constructor taking the downloadables (add it): the real two-file retriever fails when its second file answers 204 (today it saves an empty file), and leaves that file's previous copy unchanged (spec Edge Cases: several files)
### Implementation for User Story 1

- [ ] T029 [US1] Add a private `checkFileResponse` (not `checkResponse`, which ZINC and GtoPdb already declare privately) at the start of `transferResponseBody` in `src/main/java/org/reactome/retrievers/BasicFileRetriever.java`: any status but 200 throws `HttpStatusException`; a 3xx message uses `SafeMessages.describeRedirect` (host only); and refuses a `Content-Type` containing `html` unless `getDownloadable().isHtmlExpected()`; `downloadFile` sends `Accept: */*` instead of the header that prefers `text/html` (research R1, #32); so T024 passes
- [ ] T030 [US1] Add `isHtmlExpected()` to `DownloadInfo.Downloadable` in `src/main/java/org/reactome/DownloadInfo.java`, reading `data-model.md` Resource.downloads[].htmlExpected (default false), so T025 passes
- [ ] T031 [US1] Before merging, run the survey in quickstart §2 (a download run of this build) on the release server; set `"htmlExpected": true` in `src/main/resources/identifier-resources.json` for each download whose real file is served as HTML, on every entry sharing its `localName` (the existing `src/test/java/org/reactome/utils/SharedLocalFileConfigurationTest.java` checks they agree), and fix any URL the new status check refuses; paste the refusals and what was done in the pull request
- [ ] T032 [US1] Change the "Incomplete download of" message in `src/main/java/org/reactome/retrievers/BasicFileRetriever.java` to use `SafeMessages.describeUrl`, so T027 passes
- [ ] T033 [US1] Give the listing fetch in `src/main/java/org/reactome/resource/flybase/FlyBaseFileRetriever.java` (it reads the body itself with `URL.openStream()`, line 85, research R3) the same status check but not the HTML refusal (the listing is an HTML page; research R3), with a test in `src/test/java/org/reactome/resource/flybase/FlyBaseFileRetrieverTest.java` that a 204 and an `http`→`https` 301 fail with a message naming the status (today the body is read as a listing), a 500 fails (a guard: `openStream` already throws), and an HTML listing does not; add the seam that test needs, a package-private `FlyBaseFileRetriever` constructor taking the `Downloadable` (today it hard-codes `new DownloadInfo("FlyBase")`, and `RegexNameBasicFileRetriever` is private)
- [ ] T034 [US1] Run the existing COSMIC, Pharos, GtoPdb, ZINC and authentication retriever tests to confirm their own status handling still works with T029 (`mvn test`)

**Checkpoint**: no failure kind in User Story 1 changes an existing file (SC-001); T024–T027 and T028 seen failing on the old code (T026 may already pass: say so in the pull request).

---

## Phase 5: User Story 3 - An unknown resource name is refused up front (Priority: P2)

**Goal**: an unknown `-r` name stops the run before anything happens, lists the valid names and suggests a case-only match.

**Independent Test**: run with `-r COMSIC` and `-r COSMIC,Nope`; nothing runs, the message names the unknown names and lists the valid ones, exit status 2 (quickstart §1, row 3).

### Tests for User Story 3 ⚠️ (write first, see them fail)

- [ ] T035 [P] [US3] Write `src/test/java/org/reactome/run/ResourceNamesTest.java`: names checked exactly against `data-model.md` Resource.name (case-sensitive, not trimmed); `COMSIC`, `""` and `" HGNC"` unknown; `cosmic` unknown with "did you mean COSMIC?"; a mix of known and unknown refused as a whole; message format per `contracts/cli.md` "`-r` names"; `HGNC,HGNC` refused with "Repeated resource name(s): HGNC" (FR-027, contracts/cli.md)
- [ ] T036 [P] [US3] Add to `src/test/java/org/reactome/run/RunCommandTest.java`: an unknown `-r` name, and a repeated one, each return exit status 2 with no retriever, processor or creator called, and the configuration file is not read

### Implementation for User Story 3

- [ ] T037 [US3] Implement `src/main/java/org/reactome/run/ResourceNames.java`: match each name per `data-model.md` Resource.name against the keys of `identifier-resources.json`, and build the message with the `-l` list; refuse a name given more than once (FR-027), with the "Unknown" line before the "Repeated" line when both apply (contracts/cli.md); so T035 passes
- [ ] T038 [US3] Call `ResourceNames` first in `src/main/java/org/reactome/run/RunCommand.java`, before `ConfigParser` is set, returning 2 on unknown or repeated names, so T036 passes
- [ ] T039 [US3] Document `-r` checking and exit status 2 in `README.md` and in the usage text in `src/main/java/org/reactome/Main.java`

**Checkpoint**: SC-004 holds; T035, T036 seen failing on the old code.

---

## Phase 6: User Story 5 - Every download is written in full or not at all (Priority: P1)

**Goal**: every retriever writes through a temporary file moved into place; the UniProt mapping fails on any `curl` failure instead of writing a short file.

**Independent Test**: make each download that writes its own file fail part way; the previous file is unchanged, no partial file is read, and a rerun downloads again (quickstart §1, row 5).

### Tests for User Story 5 ⚠️ (write first, see them fail)

- [ ] T040 [P] [US5] Write `src/test/java/org/reactome/retrievers/UniProtMapperRetrieverTest.java` (graph database and curl replaced by test seams, research R9): a batch failing after earlier batches succeeded leaves the previous file unchanged and creates none if there was none; a curl non-zero exit fails the download; a job status `ERROR` or `FAILED` fails at once without waiting; a full success writes the header and every pair; a job status `NEW` keeps polling, and `FAILED` and `ABORTED` fail at once like `ERROR`; a results answer of 200 that is an error message, an HTML page or empty fails the download (FR-030), while `failedIds` are logged with their count and do not; a batch that fails once and then succeeds is resubmitted and the download succeeds, and one that fails 4 times fails it; a job still running after 5 minutes by a fake clock is a failed try, however long each status poll took; every curl command line carries `--connect-timeout 120`, with `--max-time 60` on submit and status and `--max-time 600` on results (research R9, R17)
- [ ] T041 [P] [US5] Write `src/test/java/org/reactome/retrievers/SelfReferringUniProtRetrieverTest.java`: two successive refreshes leave the file with each accession once (no appending, research R8); a failure part way leaves the previous file
- [ ] T042 [P] [US5] Write `src/test/java/org/reactome/retrievers/SingleRetrieverWriteTest.java`: a stale `<localName>.<UUID>.part` from a killed run is removed before writing; `<localName>.x.part`, and `<otherName>.<UUID>.part` where `otherName` starts with `localName.`, are not; and the written file keeps umask permissions (FR-020, `data-model.md` Download)
- [ ] T043 [P] [US5] Write tests in `src/test/java/org/reactome/resource/flybase/FlyBaseFileRetrieverTest.java`, `src/test/java/org/reactome/resource/pharostargets/PharosTargetsFileRetrieverTest.java` and `src/test/java/org/reactome/resource/pharosligands/PharosLigandsFileRetrieverTest.java` with a local server that accepts the connection and never answers, timeouts set to one second (FlyBase through the constructor T033 adds): the FlyBase listing fetch and both Pharos requests fail after their read timeout (FR-026, research R17)

### Implementation for User Story 5

- [ ] T044 [US5] Move `writeLocalFile` and `LocalFileWriter` from `src/main/java/org/reactome/retrievers/BasicFileRetriever.java` to `src/main/java/org/reactome/retrievers/SingleRetriever.java` unchanged, and add the stale `.part` clean-up for the same target, matching only `<localName>.<UUID>.part` exactly per `data-model.md` Download, so T042 passes
- [ ] T045 [US5] Rewrite `downloadFile` in `src/main/java/org/reactome/retrievers/SelfReferringUniProtRetriever.java` to write all lines in one `writeLocalFile` call, so T041 passes
- [ ] T046 [US5] Rewrite `downloadFile` in `src/main/java/org/reactome/retrievers/UniProtMapperRetriever.java` to collect every batch, then write header and pairs in one `writeLocalFile` call; run curl with `--fail --show-error`, check every process's exit status, fail on job status `ERROR`, `FAILED` or `ABORTED` and keep polling on any other, parse each results answer with org.json and fail the batch unless it is an object with a `results` array, log `failedIds` with their count, and resubmit a failed batch up to 3 times after 10, 30 and 90 seconds, the waits being a list tests set to zero (FR-030, research R9), measure the 5-minute job wait by a clock the tests can replace instead of summing sleeps, and add `--connect-timeout 120` to each curl call with `--max-time 60` on submit and status and `--max-time 600` on results (research R9, R17); add the seams T040 needs; so T040 passes
- [ ] T047 [US5] Check that `isFileZeroSize` in `src/main/java/org/reactome/retrievers/UniProtMapperRetriever.java` still reads the same file as `getLocalFilePath()` and that the 2-day rule re-downloads after a failure (FR-019); fix and test if not
- [ ] T048 [US5] Set two-minute connect and read timeouts on the FlyBase listing fetch in `src/main/java/org/reactome/resource/flybase/FlyBaseFileRetriever.java` and on the GraphQL requests in `src/main/java/org/reactome/resource/pharostargets/PharosTargetsFileRetriever.java` and `src/main/java/org/reactome/resource/pharosligands/PharosLigandsFileRetriever.java` (research R17), as fields the tests can set, so T043 passes
- [ ] T049 [US5] Before merging, run quickstart §4 step 4 (a live UniProt-mapped download) and record the result in the pull request

**Checkpoint**: SC-007 holds; T040–T043 seen failing on the old code.

---

## Phase 7: User Story 6 - A file that maps nothing, or far too little, is refused (Priority: P2)

**Goal**: every resource's processed file must map at least its minimum number of identifier pairs, or nothing is inserted for it and the run fails.

**Independent Test**: a fake processor mapping 0 pairs, or fewer than the minimum, is refused with the count and minimum, nothing is inserted, and the other resources still are (quickstart §1, row 6).

### US6a: the check (minimum 1 for every resource) and the counter: one pull request

#### Tests ⚠️ (write first, see them fail)

- [ ] T050 [P] [US6] Write `src/test/java/org/reactome/run/IdentifierPairCheckTest.java`: pair count per `data-model.md` Identifier pair count (sum of set sizes; for OtherIdentifiers, over species); 0 refused as "maps nothing" (FR-021); 1 below minimum refused with count and minimum (FR-022); exactly the minimum accepted; message names the resource and its local files per `contracts/cli.md` "Insert step"
- [ ] T051 [P] [US6] Write `src/test/java/org/reactome/run/MinimumIdentifierPairsConfigurationTest.java`: every resource in `src/main/resources/identifier-resources.json` has `data-model.md` Resource.minimumIdentifierPairs as an integer of at least 1; a parsed entry without it, or with 0, is a configuration error
- [ ] T052 [P] [US6] Add to `src/test/java/org/reactome/run/RunCommandTest.java`: a resource refused by the pair check gets status `FAILED`, its creator is never made, the next resource is inserted, and the exit status is 1 (FR-023)
- [ ] T053 [P] [US6] Write `src/test/java/org/reactome/tools/IdentifierPairCounterTest.java` with fake processors: prints one `resource<TAB>pairs` line per resource, with the count per `data-model.md` Identifier pair count, makes no creator and inserts nothing, and reports a processor that throws without stopping the rest

#### Implementation

- [ ] T054 [US6] Add `getMinimumIdentifierPairs(String resourceName)` to `src/main/java/org/reactome/utils/ResourceJSONParser.java`, failing on a missing or invalid value per `data-model.md` Resource.minimumIdentifierPairs (never a default)
- [ ] T055 [US6] Implement `src/main/java/org/reactome/run/IdentifierPairCheck.java`, counting pairs per `data-model.md` Identifier pair count and refusing per its outcome table (research R10), so T050 passes
- [ ] T056 [US6] Call `IdentifierPairCheck` in `src/main/java/org/reactome/run/RunCommand.java` after the processor's map is built and before the creator is made, recording a refusal as `FAILED`, so T052 passes
- [ ] T057 [US6] Add `"minimumIdentifierPairs": 1` to every resource in `src/main/resources/identifier-resources.json`, so T051 passes
- [ ] T058 [US6] Implement `src/main/java/org/reactome/tools/IdentifierPairCounter.java`: runs each resource's processor through `ResourceFactory` on the files already downloaded and prints `resource<TAB>pairs`, inserting nothing (research R11, quickstart §2), so T053 passes
- [ ] T059 [US6] Document `minimumIdentifierPairs` and how to set it in `README.md`, per `contracts/identifier-resources.md`

### US6b: measured minimums: a second pull request

- [ ] T060 [US6] Run `IdentifierPairCounter` on the release server after a download run, into a scratch directory, of a build that includes US5, with read-only access to the graph database the release is building, and on the ZINC15 files the release uses (quickstart §2); compare each count with the previous release's link count; keep the output for the pull request
- [ ] T061 [US6] Set each resource's `minimumIdentifierPairs` in `src/main/resources/identifier-resources.json` to about half its measured count, rounded down to two significant figures (`data-model.md` Resource.minimumIdentifierPairs; contracts/identifier-resources.md "Setting it"); paste the counts and the values in the pull request; ZincTarget and ZincSubstances get theirs from the files the release uses (research R11)

**Checkpoint**: SC-008 holds; T050–T053 seen failing on the old code.

---

## Phase 8: User Story 4 - COSMIC links match on the primary gene name only (Priority: P3)

**Goal**: a human protein is linked to COSMIC only through its first (official) gene name.

**Independent Test**: process a small COSMIC genes file against fake proteins whose primary names and synonyms are known; only primary-name matches are linked (quickstart §1, row 4).

### Tests for User Story 4 ⚠️ (write first, see them fail)

- [ ] T062 [P] [US4] Extend `src/test/java/org/reactome/resource/cosmic/COSMICFileProcessorTest.java`, through a seam that receives each ReferenceGeneProduct's own ordered gene names (not the flattened `mapUniProtIdentifiersToCosmicGeneNames`, research R13), with spec US4 acceptance scenarios 1–5: primary-name match linked to that name only; synonym-only match not linked (TADA2A with synonym ADA2); no gene names not linked; two ReferenceGeneProducts on one accession each contribute their primary name; nothing matching is refused as today (FR-015)

### Implementation for User Story 4

- [ ] T063 [US4] Change `src/main/java/org/reactome/resource/cosmic/COSMICFileProcessor.java` (lines 45–49, research R13) to take only the first gene name of each ReferenceGeneProduct, skipping those with none, and add the seam T062 uses, so T062 passes
- [ ] T064 [US4] Run the quickstart §3 checks against the current release's graph database (first gene name is the official symbol; accessions checked against UniProt first) and count the accession–symbol pairs removed and added on the same COSMIC file, with a sample of each, for the pull request (FR-016, SC-005)

**Checkpoint**: no COSMIC link is made through a synonym; T062 seen failing on the old code.

---

## Phase 8b: User Story 7 - The download verifier refuses a missing file or one that shrank by more than 10% (Priority: P1)

**Goal**: the verifier Jenkins runs after every download fails on a missing file, as
today, and on a file more than 10% smaller than the same file in the previous release
(research R20). Numbered after Phase 9 because it was added on 2026-12-28; it does not
depend on the other stories and goes in before the next release.

**Independent Test**: quickstart §1, row 7.

### Tests for User Story 7 ⚠️ (write first, see them fail)

- [ ] T071 [P] [US7] Write `src/test/java/org/reactome/verifier/VerifierTest.java` against a seam added to `src/main/java/org/reactome/verifier/Verifier.java` in its own commit that changes no behaviour (the check, taking the download directory, the previous listing, the percentage and the expected `localName`s, and returning the problems, without `System.exit` or S3), with a listing written as the download job writes it (`<size> downloads/<path>`): a missing file fails; a file 11% smaller fails, naming both sizes and the decrease; files 10% smaller, larger, new (not listed) and listed at 0 bytes pass; with a percentage of 25, a file 20% smaller passes and one 30% smaller fails; `biomart/a.txt` is compared with its own line, not with a top-level `a.txt`; a `./<path>` line is matched too. On today's code the size cases pass when they should fail (research R20), which shows the test fails
- [ ] T072 [P] [US7] Add to `src/test/java/org/reactome/verifier/VerifierTest.java`: a listing that cannot be read, one that repeats a path, and one with a line that is not a size and a path each fail, saying so; a path with a space is read whole; a file whose size cannot be read fails; `--max_decrease_percent` of -1, 101 and `ten` is refused with exit 2 before any check (contracts/cli.md, "Download verifier")

### Implementation for User Story 7

- [ ] T073 [US7] In `src/main/java/org/reactome/verifier/Verifier.java` and `src/main/java/org/reactome/verifier/TooSmallFile.java`: add `--max_decrease_percent` (default 10, 0 to 100); read the listing once, taking each line's size and the rest of the line as the path; strip `downloads/` or `./` and look each file up by its path under the download directory; fail on a file more than the percentage smaller, a repeated path, a malformed line, or a size that cannot be read; print each problem as contracts/cli.md says; so T071 and T072 pass (spec FR-031 to FR-033)
- [ ] T074 [US7] In `Jenkinsfile-Downloads`, add a string parameter `MAX_DECREASE_PERCENT` (default `10`) and pass it to the verifier as `--max_decrease_percent`; after #52 merges, as #52 also changes this file
- [ ] T075 [US7] Document in `README.md` what the verifier checks, the percentage and the job parameter, per contracts/cli.md, "Download verifier"
- [ ] T076 [US7] Before merging, run quickstart §2, "Verifier sizes", on the release server, and record in the pull request each file more than 10% smaller and what was done about it

**Checkpoint**: on a listing in the download job's format, the verifier fails on a missing file and on a file more than 10% smaller, and T071 and T072 were seen failing on today's verifier.

---

## Phase 9: Polish and cross-cutting

- [ ] T065 [P] Check that `README.md` and the comments in `src/main/resources/identifier-resources.json` claim no more than the code does (CLAUDE.md review checklist)
- [ ] T066 Once US1 has merged, update the "Not yet true everywhere" note under principle I in `.specify/memory/constitution.md`: the shared download now checks the status and refuses HTML, but per-resource column checks are still partial; bump the version (PATCH) as its Governance section says
- [ ] T067 Open a follow-up issue for minimums per file or species in resources with several files (spec Edge Cases; research R11), and one for the limits left to spec 002 (research R16: static caches across resources in one JVM, the shared graph session used from parallel downloads; spec Edge Cases: pairs whose identifiers match nothing in the graph), or add them to #50
- [ ] T068 Run the quickstart §4 live checks on the release server and record which ran in the last story's pull request
- [ ] T069 After the first release run with these changes, confirm no resource was inserted from a file below its minimum (SC-009), compare each resource's link count with the previous release (this is what catches pairs that match nothing in the graph), and open an issue for any that dropped by more than half, and for any skipped resource (contracts/cli.md, recovery)
- [ ] T070 Close the issues this feature covers, as the plan's "Open issues this feature covers" table says (#26, #29, #30, #31, #34, #35), each with a comment listing the pull requests that delivered it; comment on #32, #38 and #42 with what was done and what stays open

---

## Notes from the fifth review of #44 (apply in the named task's pull request)

The fifth review (of commit 92a0fb2) found nothing that would insert wrong links or
stop the release as designed. By the stop rule agreed for #44, its findings are not
fixed in the design pull request; each is applied by the pull request that does the
task named, and that pull request's own review checks it.

- **T023** (medium), applied 2026-12-27: make it a merge gate for US2, not just an
  issue. T023 is now the gate, and the `Jenkinsfile-Insertion` change makes the
  insertion job read only the files the download job uploaded.
- **T023** (medium), settled 2026-12-27: a resumed insertion must not reuse an old
  copy of the downloads. The changed insertion job copies them afresh on every run,
  a resumed one included, so there is no rule left to restore.
- **T028** (medium): it is a US1 test; label it US1 in plan.md's tree and in quickstart
  §1 (it is under row 2, which is US2). Make the previous copy at least 3 days old, or
  the fresh-file rule skips the download and the test passes on today's code.
- **T016, T018** (low): add `freshFiles` to the fields T016 records (applied 2026-12-28 with M2 of a later review). In T018, take the "before"
  snapshot once, before the first attempt, not per attempt; a resource that shares a
  `localName` with one downloaded earlier in the run is reported fresh, which is
  acceptable but say so. In T014, back-date the existing file so the "rewrites" case
  does not depend on timestamp resolution.
- **T023** (low), applied 2026-12-27: in contracts/cli.md, move the "skipped because fresh" bullet
  below the paragraph on Guide to Pharmacology and ZINC exceptions it now splits.
- **T023** (low), applied 2026-12-27: "delete the bad file first, or a rerun skips it as fresh" holds for a
  manual run or a download job that failed before archiving; a finished download job
  deletes `downloads/`, so a rerun starts empty. Say which.
- **T023** (low), applied 2026-12-27: finishing the insertion job by hand after skipping the last resource
  leaves the build marked failed (nothing found downstream reads it) and the last
  `graph.db.before.addlinks.<resource>.<release>` dump on disk; say both.
- **T031** (low): the hand `curl` in quickstart §2 cannot show a 308 in the
  middle of a chain or an `http`→`https`→`http` chain; also record each hop with
  `curl -sIL`, or rely on the survey run itself.
- **T046** (low): with `--max-time 60` on submit and status, their connect timeout is
  in effect 60 seconds; one try of a batch is about 17–18 minutes, not 16. Correct R9
  and R17.
- **Here** (low): the "Parallel opportunities" list still has US5 in parallel with US1,
  and the MVP section leaves out Phase 2b; US5 comes after US1 and Phase 2b before US2.
- **T022** (low, older text): research R15 cites `ZincFileProcessorHelper.java:281-284`
  for the CAPTCHA failure; a CAPTCHA redirect throws at line 330.

## Dependencies and execution order

### Phase dependencies

- **Setup (Phase 1)**: none. T001 and T002 can run at once.
- **ZINC15 (Phase 2b)**: none. T007 and T008 are their own pull request; T022 and T077 are done (T022 possibly replaced by automated access) before the next release.
- **Foundational (Phase 2)**: none; blocks US1 and US2 (they use `SafeMessages`).
- **US2 (Phase 3)**: after Phase 2. Blocks US3 and US6, which change `RunCommand`.
- **US1 (Phase 4)**: after US2, whose pull request brings Phase 2 (`SafeMessages`). T031 (the survey) before merging.
- **US3 (Phase 5)**: after US2.
- **US5 (Phase 6)**: after US1: its FlyBase timeout test (T043) uses the constructor T033 adds, T048 and T033 change the same listing fetch, and T044 touches `BasicFileRetriever.java`, as T029 and T032 do.
- **US6 (Phase 7)**: after US2 (T056 uses `RunCommand`, T058 uses `ResourceFactory`). US6b after US6a has merged and been run on the release server.
- **US4 (Phase 8)**: independent; any time.
- **US7 (Phase 8b)**: independent of the other stories (the verifier is its own jar); before the next release. T074 after #52 merges.
- **Polish (Phase 9)**: T065 with each pull request; T066 after US1 has merged; T067 any time; T068–T070 at the end.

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
Together: T009 RunReportTest.java, T010 (then T011 and T014) RunCommandTest.java, T012 MainTest.java, T013 ResourceFactoryTest.java, T015 WriteResultCheckTest.java.
Then:     T016 RunReport → T017 ResourceFactory → T018 RunCommand → T019 write results → T020 Main → T021 README.
```

## Parallel example: User Story 5

```text
Together: T040 UniProtMapperRetrieverTest, T041 SelfReferringUniProtRetrieverTest, T042 stale .part test, T043 timeout tests.
Then:     T044 (move writeLocalFile) → T045 and T046 (different files; once T044 is done, they can be done together) → T047 → T048 timeouts → T049 live UniProt check.
```

## Implementation strategy

### MVP: User Story 2

Phase 1, Phase 2, then User Story 2: from then on a failed download or insertion fails
the run and is named in the summary, which is what Jenkins needs to stop a bad release.
Stop and check it on the release server (quickstart §4, step 3) before going on.

### Incremental delivery

0. ZINC15 (Phase 2b, #38): remove the 6 resources that check listings, and, unless
   ZINC gives automated access, try and document the old-file route; and US7, the
   verifier: both before the next release, which the verifier stops today on the
   missing ZINC15 files.
1. US2 (with `SafeMessages`): failures are visible.
2. US1: error pages and unfollowed redirects can no longer become files.
3. US3: typos in `-r` stop at once.
4. US5: UniProt-derived files are written whole, and curl failures are caught.
5. US6a, then US6b: files that map nothing or too little are refused.
6. US4: COSMIC links lose their synonym matches.

Each step is one pull request that ticks its tasks here with its number, passes
`mvn test`, says what was tried live, and gets the adversarial review in CLAUDE.md
before merging.
