# Implementation Plan: Close download and linking safety gaps

**Branch**: `001-download-safety-gaps` | **Date**: 2026-12-24 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `specs/001-download-safety-gaps/spec.md`

## Summary

Six gaps let a stale, partial or broken file be inserted, or a failure pass unreported.
The approach, from [research.md](./research.md):

- **A run report** (User Story 2) replaces `Main`'s unsafe retry set. It keeps one
  outcome per resource, skips inserting a resource whose download failed, keeps going
  after one resource fails, logs a summary, and exits 1 on any failure. Every other
  story reports its failures through it, so it comes first.
- **The shared download** (User Story 1) refuses any status but 200, including a
  redirect the JDK did not follow. It already refuses 4xx and 5xx (the JDK throws)
  and bodies shorter than their announced length.
- **`-r` names** (User Story 3) are checked against `identifier-resources.json` before
  anything runs, with exit status 2.
- **Whole-file writes** (User Story 5): the temp-file-and-move helper moves down to
  `SingleRetriever`, so the two UniProt retrievers can use it. The UniProt mapping also
  stops ignoring `curl` failures.
- **One central pair check** (User Story 6) sits on the insertion path and refuses a
  resource whose file maps 0 pairs, or fewer than its new `minimumIdentifierPairs` in
  `identifier-resources.json`.
- **COSMIC** (User Story 4) matches each protein's first gene name only.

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
(proportional to its size) and one status read per download.

**Constraints**: a failed or refused resource never replaces a good file and is never
inserted; messages carry no credentials or signed URLs; the retry count (4 attempts) and
the 2-day freshness rule stay as they are.

**Scale/Scope**: 53 resources in `identifier-resources.json`, downloaded in parallel;
the change touches `Main`, the retriever base classes, the two UniProt retrievers, the
COSMIC processor and the resource JSON.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

The constitution is version 0.1.0 (draft).

| Principle | Check | Before research | After design |
|---|---|---|---|
| I. A wrong link is worse than a missing one | Error pages, cut-short bodies, partial files and files that map too little are refused; a resource that could not be refreshed is reported and not inserted in that run. | Pass (it is the feature's goal) | Pass. One remaining limit: a body ended only by closing the connection cannot be detected (R2); the minimum pair count (US6) covers it. |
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
Main.java                                  # parse args, call RunCommand, System.exit(status)
run/RunCommand.java                        # new: -r check, downloads, insertions, summary, status
run/ResourceFactory.java                   # new: finds a resource's retriever, processor and creator by name
run/RunReport.java                         # new: per-resource outcomes (thread-safe), summary, exit status
run/ResourceNames.java                     # new: validate -r names, case-only suggestion (US3)
run/IdentifierPairCheck.java               # new: count pairs, compare with minimum (US6)
retrievers/SingleRetriever.java            # gains writeLocalFile + LocalFileWriter, stale .part cleanup (US5)
retrievers/BasicFileRetriever.java         # checkResponse in transferResponseBody (US1); helper moved up
retrievers/UniProtMapperRetriever.java     # one writeLocalFile; curl --fail, exit status, job ERROR (US5)
retrievers/SelfReferringUniProtRetriever.java  # one writeLocalFile, no append (US5)
resource/flybase/FlyBaseFileRetriever.java # listing fetch audited; R1 check if it reads a body itself (US1)
resource/cosmic/COSMICFileProcessor.java   # first gene name only (US4)
utils/SafeMessages.java                    # new: describeUrl, describeRedirect, describe(Throwable) (FR-017)
utils/zinc/ZincBasicFileRetriever.java     # uses SafeMessages.describeRedirect
utils/ResourceJSONParser.java              # getMinimumIdentifierPairs(resourceName)
tools/IdentifierPairCounter.java           # new: print pair counts per resource, no insertion (US6)
src/main/resources/identifier-resources.json   # minimumIdentifierPairs per resource (US6)
README.md                                  # exit status, -r checking, minimums

src/test/java/org/reactome/
├── run/RunCommandTest.java, RunReportTest.java, ResourceNamesTest.java, IdentifierPairCheckTest.java, ResourceFactoryTest.java   # new
├── tools/IdentifierPairCounterTest.java               # new
├── run/MinimumIdentifierPairsConfigurationTest.java   # new: every resource has a valid minimum
├── retrievers/BasicFileRetrieverResponseTest.java     # new: statuses, redirect, cut-short chunked body
├── retrievers/UniProtMapperRetrieverTest.java, SelfReferringUniProtRetrieverTest.java   # new
├── utils/SafeMessagesTest.java                        # new
└── resource/cosmic/COSMICFileProcessorTest.java       # extended
```

**Structure Decision**: single Maven module, as today. The run logic moves out of
`Main` into a new `org.reactome.run` package, so it can be tested without `System.exit`,
the network or a graph database. Retrievers and creators are still found by name, as
today, through a small factory that `RunCommand` takes as an argument and tests replace
with fakes.

## Delivery: pull requests in order

Each pull request ticks its tasks in `tasks.md` with its number, passes `mvn test`, and
gets the adversarial review in CLAUDE.md.

1. **US2, run report and exit status.** Adds `run/` (without the pair check), fixes the
   parallel-set race, skips inserting a resource whose download failed, and keeps going
   after a failed insertion. Adds `SafeMessages` (R12), which the summary needs. Others
   build on it.
2. **US1, shared download response check.** Independent of 1 in code; its failures only
   reach the exit status once 1 has merged.
3. **US3, `-r` names.** Small, after 1 (it uses `RunCommand`).
4. **US5, whole-file writes and UniProt curl checks.**
5. **US6a, central pair check (minimum 1 for all) and `IdentifierPairCounter`.** After 1.
6. **US6b, measured minimums.** After running the counter on the release server, and
   before the next release run: until then every minimum is 1 (spec, Edge Cases).
7. **US4, COSMIC primary name.** Any time; needs the graph-database checks in
   quickstart §3 for its description.

## Spec changes made after research

Found during research and made in the spec on 2026-12-24, with the user's agreement
(recorded under the spec's Clarifications):

- **FR-003 and US1 scenario 3**: a body ended only by closing the connection, with no
  length and no chunking, cannot be detected (R2). Narrow it to "whether the server
  announced its length or sent the body in chunks", and add an edge case that such a
  short body is caught only by the minimum pair count.
- **FR-010**: state the current count, "4 attempts (once, then 3 retries)", which the
  log will also say (R5).
- **SC-008**: met by one central check tested once with fakes plus a test that every
  resource has a minimum (R10), rather than separate tests per resource.

## Complexity Tracking

No constitution violations to justify.
