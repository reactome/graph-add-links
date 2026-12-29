# Research: Close download and linking safety gaps

Phase 0 of [plan.md](./plan.md). Each entry records what the code on `main` (at
`f56c64d`) does today, the decision, and what else was considered. Paths are relative
to `src/main/java/org/reactome/`.

## R1. What the shared download already refuses (User Story 1)

**Today**: `BasicFileRetriever.downloadFile` never calls `getResponseCode`. But
`HttpURLConnection.getInputStream()` already throws for any status of 400 or more
(`FileNotFoundException` for 404, `IOException` otherwise), so 4xx and 5xx answers are
refused today, and `writeLocalFile` leaves the previous file in place. What still gets
saved as the file is:

- a 3xx the JDK did not follow (it follows same-protocol redirects by default, but not
  `http`→`https` or back), whose body is usually a short HTML page;
- any 2xx other than 200 (204 No Content saves an empty file; 1xx cannot reach here);
- a body cut short when the server gave no `Content-Length` (see R2).

A same-protocol redirect is followed silently, so a 302 to a login page on the same
host that answers 200 reaches the file as a 200 (the real case in #22).

**Decision** (revised 2026-12-25 after the review of #44): add a private
`checkFileResponse` step at the start of `BasicFileRetriever.transferResponseBody`, so
every retriever that copies a response through it is covered (the shared download,
`AuthenticationBasicFileRetriever`, COSMIC's authenticated download, and also
`GuideToPharmacologyFileRetriever.java:99` and `ZincBasicFileRetriever.java:62`, whose
own checks already refuse what this one does, so for them it is redundant and
harmless). The name avoids the private `checkResponse` methods ZINC and GtoPdb already
declare. It:

- refuses any status but 200 with an `HttpStatusException` (which `DownloadFailures`
  would treat as "service unavailable" for 503, should a shared download ever run
  under it; today only BioMart does), and for a 3xx names the status and the
  redirect's host only (FR-002), never its path, query string or user info;
- refuses a `Content-Type` containing `html`, whichever redirects led there, unless the
  resource's download entry has `"htmlExpected": true` (FR-025, the user's choice).
  Which resources really serve HTML, and which will newly fail the status check (a
  308, or a redirect between `http` and `https`, which `curl -L` follows and
  `HttpURLConnection` does not), is found by a survey before the change merges: a full
  download run of the US1 build into a scratch directory, listing every refusal
  (quickstart §2), so no legitimate download starts failing. Entries that share a
  `localName` (15 file names: `IntEnz.dat`, `gtp-ligands.csv`,
  `zinc_uniprot_ortholog.csv` and the 12 `biomart/*_uniprot` files) must be configured
  alike, `htmlExpected` included; the existing
  `src/test/java/org/reactome/utils/SharedLocalFileConfigurationTest.java` already
  compares their whole download entries.
- sends `Accept: */*`, not today's header that prefers `text/html` (#32).

206 is not accepted: no download asks for a range.

**Alternatives**: refusing any redirect unless the resource allows it (compare
`getURL()` with the requested URL). Not chosen by the user; the HTML check catches
login pages wherever they come from. Turning off redirect following everywhere:
rejected, as resources whose hosts redirect today (same protocol) would start failing.

## R2. Detecting a body cut short without a length (FR-003)

**Today**: `transferResponseBody` compares the bytes received with `Content-Length`
when the server sends one. For a **chunked** response the JDK's chunked stream throws
`IOException` ("Premature EOF") when the connection ends inside a chunk or before the
final zero-length chunk, so that case already fails and is only missing a test.

**Finding**: a response with neither `Content-Length` nor chunked encoding (an
HTTP/1.0-style body ended by closing the connection) cannot be told apart from a
complete one: the end of the connection is the only end marker it has.

**Decision**: keep the length check, add a test that proves a cut-short chunked body
fails (a raw `ServerSocket` test server, since `HttpServer` always ends chunks
properly), and record the close-delimited case as a limit of HTTP, not a gap the code
can close. User Story 6's minimum pair count catches such a short file only when it
lost more than about half its pairs, and not while the resource's minimum is 1.
**This narrows FR-003**, which now says "whether the server announced its length or
sent the body in chunks" (plan, "Spec changes made after research").

## R3. Which downloads have their own HTTP handling (FR-005)

| Download | Status check today | After this feature |
|---|---|---|
| `BasicFileRetriever` (and FlyBase's `RegexNameBasicFileRetriever`) | none (4xx/5xx by JDK) | R1 check |
| `AuthenticationBasicFileRetriever`, COSMIC | COSMIC checks its signed-URL request | R1 check on the file transfer |
| `GuideToPharmacologyFileRetriever` | 200 only, redirects off, HTML refused | unchanged (also passes the R1 check, redundantly) |
| `ZincBasicFileRetriever` | 200 only, HTML refused | unchanged (also passes the R1 check, redundantly) |
| Pharos (GraphQL; overrides `downloadFile`, never uses `transferResponseBody`) | 200 only, no timeouts | timeouts (R17) |
| BioMart (`EnsEMBLBioMartUtils`) | 200 only, redirects followed on purpose | unchanged |
| UniProt mapping (`UniProtMapperRetriever`) | none: runs `curl` without checking its exit status | R9 (curl status, job status, results parsed) |
| `SelfReferringUniProtRetriever` (UCSC) | no HTTP; reads the graph database | R8 |

FlyBase first fetches a listing page to find the current file name. It reads the body
itself with `URL.openStream()` (`FlyBaseFileRetriever.java:85`), with no status check
and no timeout, so it gets both (R1's status check, R17). It does not get R1's HTML
refusal: the listing is an HTML page by design, and `htmlExpected` describes the
resource's file, not the listing.

**Exceptions to "the previous file stays"** (FR-001, FR-004; listed here as FR-005
requires): `GuideToPharmacologyFileRetriever` deletes its file before downloading
(`GuideToPharmacologyFileRetriever.java:78-80`), and ZINC deletes an invalid old file
(`ZincBasicFileRetriever.java:44-46`). Both are deliberate, so that a failure never
leaves a stale file to insert; with downloads now failing the run (US2), they are kept.

## R4. Recording failures while resources download in parallel (FR-009)

**Today**: `Main.retrieveResources` adds failed names to a `LinkedHashSet` from inside
`parallelStream().forEach`, which is not thread-safe: two failures at once can lose one
or corrupt the set.

**Decision**: a `RunReport` that holds one outcome per resource and stage (download,
insert; data-model.md) in a `ConcurrentHashMap` keyed by both, written once per attempt by the thread that ran it, and read only
after the stream has finished. Tests run many failing resources in parallel at least 100
times (SC-003).

**Alternatives**: `Collections.synchronizedSet` would fix the race but not keep the
reason for each failure, which FR-006 needs.

## R5. Number of attempts (FR-010)

**Today**: the first call has `attemptNumber` 1 and retries while
`attemptNumber <= 3`, so a resource that always fails is tried **4 times** (once, then
3 retries), and the log line says "attempt 1 of 3" for what is the second attempt.

**Decision**: keep 4 attempts, and make the log say so plainly ("attempt 2 of 4").
Attempts also ran back to back; they now wait between rounds (R19).

## R6. Exit status (FR-007, FR-012)

**Decision**: 0 when every resource asked for succeeded; 1 when any resource failed to
download, process or insert; 2 for a usage error such as an unknown `-r` name. Jenkins
only distinguishes zero from non-zero (spec assumption), so 2 is a convenience for
people. `System.exit` stays only in `Main.main`; the logic it calls returns the status,
so tests can check it without ending the JVM.

## R7. Checking `-r` names (User Story 3)

**Today**: JCommander splits `-r` on commas into a list; each name is turned into a
class name by string concatenation, so a typo ends in `ClassNotFoundException`.

**Decision**: before anything else (and before reading `config.properties`), compare
each name exactly with the keys of `identifier-resources.json`. Names are not trimmed
(the usage text already says "no spaces"); an empty name, a name with spaces, or a
case mismatch is unknown. For an unknown name that matches a supported one ignoring
case, suggest it. The message lists every unknown name and then the supported names as
`-l` prints them.

## R8. Writing every file whole (User Story 5)

**Today**: `writeLocalFile` (temporary `.part` file in the same directory, then
`ATOMIC_MOVE`) lives on `BasicFileRetriever`. `UniProtMapperRetriever` and
`SelfReferringUniProtRetriever` extend `SingleRetriever` and cannot reach it:

- `UniProtMapperRetriever` truncates the file, writes the header, then appends each
  batch's pairs as they come; a failure part way leaves a header and some batches.
- `SelfReferringUniProtRetriever` appends with `CREATE, APPEND` and **never truncates**,
  so each refresh appends every accession again to the previous file. Its processor
  maps into sets, so the duplicates do not change links, but the file grows every run.

**Decision**: move `writeLocalFile` and `LocalFileWriter` down to `SingleRetriever`,
unchanged, so every retriever can use it; the two UniProt retrievers build their whole
content inside one `writeLocalFile` call. Before writing, delete this file's own stale
siblings left by a killed run: only names that are exactly `<localName>.<UUID>.part`
(a UUID in its standard 36-character form), so another file's temporary file is never
touched. Another JVM's download in progress could still match; the per-file lock does
not span JVMs, and two pipeline runs on one download directory are not supported.
A failed download now leaves the previous file and its old modification time, so the
freshness rule (`fileAge.toDays() > 2`, so a file is fresh until it is 3 whole days
old) re-downloads it on the next run (FR-019), with no change to that rule.

**Alternatives**: a temp directory elsewhere: rejected, as a move across file systems
is not atomic. `Files.createTempFile`: rejected already in #18 (it makes the file 0600).

## R9. A UniProt mapping batch that fails silently

**Today**: `submitQuery` (`curl --request POST`), `jobFinished` and `getJobResults`
(`curl -s`) run curl with `Runtime.exec` and never check its exit status or the HTTP status. An error answer to
the results request is read as "no pairs" and the file is written as if complete, so
the file is short with no error, which User Story 5 is meant to prevent.

**Decision**: run curl with `--fail --show-error` (non-zero exit on HTTP errors) and
check the exit status of every curl process; treat only an explicit job status of
`ERROR`, `FAILED` or `ABORTED` as a failure at once, and keep polling on anything else
(UniProt also answers `NEW` for a queued job) until the existing 5-minute limit. Each
curl call gets `--connect-timeout` and `--max-time` (R17). A live UniProt-mapped
download is part of the checks before the change merges (quickstart §4). Any failed
batch fails the whole download, so the previous file stays.

**Batch retries** (decided 2026-12-26): a resource maps every accession, 100 per
batch, and a retry of the resource redoes every batch, so one bad batch would cost a
whole download. A failed batch (curl failure, job `ERROR`/`FAILED`/`ABORTED`, a
results answer that does not parse, or a job not finished within 5 minutes) is
therefore submitted again up to 3 times, after 10, 30 and 90 seconds, before the
attempt fails. The waits are a list the retriever takes, so tests pass zeros.

**Time limits**: today the 5-minute job limit counts only the time spent sleeping
between status polls (`UniProtMapperRetriever.java:98-118`), so slow polls stretch it.
It is measured by the clock instead. The submit and status requests get
`--max-time 60`, the results request `--max-time 600`; for the first two, the
60-second limit also caps connecting, so their `--connect-timeout 120` (R17) never
comes into play. One try of a batch is then at most about 17–18 minutes (a minute to
submit, the 5-minute job wait plus up to a minute for its last status request, and 10
for the results), and a batch that fails all 4 tries costs a little over an hour of an
attempt; a UniProt that is slow everywhere still makes the run slow, which the summary
and the logs show.

A results request that answers 200 with an error message, an HTML page or an empty
body passes curl's `--fail` and matches no pairs today, so that batch silently adds
nothing. The results answer is therefore parsed with org.json: it must be a JSON
object with a `results` array, or the batch fails (FR-030). Its `failedIds`, the
accessions UniProt could not map, are normal (an accession with no entry in the
target database) and are logged with their count, not treated as a failure; #31 asked
to fail on them only "for a reason other than no mapping", and UniProt gives no other
reason there.

Replacing curl with `HttpURLConnection` was considered and left out: it changes more
than this feature needs. The curl command line carries no credentials.

## R10. Where to refuse a file that maps nothing or too little (User Story 6)

**Today**: 4 processors (HGNC, VGNC, COSMIC, Orphanet) and 2 shared helpers
(`EnzymeDatFileProcessor` for ENZYME and ExplorEnz; `ZincFileProcessorHelper` for 6 of
the 9 ZINC resources) refuse an empty result; about 40 processors do not.
`PharmacoDBFileProcessor` fails on some bad files only by accident, and
`OtherIdentifiersFileProcessor` only logs and skips (its zero-row check is at download
time, in `EnsEMBLBioMartFileWriter`). Every resource's insertion goes through one path in
`Main.getIdentifierCreator`: build the processor, call `getSourceToResourceIdentifiers()`
(or, for OtherIdentifiers, `getSpeciesToUniProtToOtherIdentifiers()`), and pass the map
to the creator, which writes then inserts.

**Decision**: one check on that path, after the map is built and before the creator is
made: count the **source-to-resource identifier pairs** (the sum of the set sizes; for
OtherIdentifiers, summed over species) and refuse when the count is 0 (FR-021) or below
the resource's minimum (FR-022), naming the resource, its local files, the count and
the minimum. Nothing is inserted for a refused resource, because the creator is never
made. The existing per-processor checks stay: they fail earlier with more specific
messages.

**Alternatives**: adding the check to each of ~40 processors: more code, more tests,
and easy to miss in a new resource. A default method on `FileProcessor`: OtherIdentifiers
does not use the common map, and processors do not know their resource's name.

## R11. Where the minimum lives and how it is set (FR-022, clarification)

**Decision**: a new key `"minimumIdentifierPairs"` (a positive integer) in each
resource's entry in `src/main/resources/identifier-resources.json`, read through
`ResourceJSONParser`. A resource without the key, or with a value below 1, fails with a
configuration error; a unit test checks every resource has one, so a new resource cannot
be added without it.

Values are set at about half of each resource's current pair count, rounded down to two
significant figures (12,345 pairs → 6,100). To measure the counts, a small command,
`org.reactome.tools.IdentifierPairCounter`, runs each resource's processor on the files
already downloaded and prints the pair counts without inserting. The old code can
write UniProt-derived files short without an error (#30, #31), so the counts are not
taken from an old archive: the counter is run once on the release server, after a
download run of a build that includes User Story 5, into a scratch directory, with
read-only access to the graph database the release is building (COSMIC and the
UniProt-derived processors read it). Each count is also compared with the resource's
link count in the previous release, and a large gap is looked into before setting the
value. The output is pasted in the pull request that sets the values.

Two limits:
- **ZINC**: the 6 ZINC15 resources that query listings while processing are removed
  until #38 is fixed (R15). ZincTarget and ZincSubstances are measured on the files the
  release uses: from ZINC's automated access if it comes, or else the old files.
- **Several files**: the minimum is on a resource's total, so for EnsEMBLGene,
  EnsEMBLPeptide, EnsEMBLTranscript and OtherIdentifiers (a file per species), and for
  OMIM, CTDGene and PharmacoDB (two files each), one file or species mapping nothing can
  pass. Recorded as a known limit in the spec, with a follow-up issue.

User Story 6 therefore ships in two pull requests: the check with every minimum at 1
(which is FR-021 alone) and the counter; then the measured minimums.

## R12. Keeping credentials and signed URLs out of messages (FR-017)

**Finding**: `transferResponseBody`'s "Incomplete download of" message includes
`httpURLConnection.getURL()` in full. COSMIC, whose signed URL's query string grants
access, already replaces that message (#20, `COSMICFileRetriever.java:132-164`), but
another resource's URL could still carry a query string or user info. The new run
summary would repeat such messages.

**Decision**: a small `org.reactome.utils.SafeMessages` with `describeUrl(URL)` (host and
path only) and `describe(Throwable)` (the message chain with any URL's query string and
user info removed), and `describeRedirect(HttpURLConnection)` (the redirect target's
host only, FR-002). ZINC keeps its own `describeRedirect` (host and path, as its
messages say today) but builds it with `describeUrl`. The incomplete-download message
uses host and path. The run summary passes every reason through
`describe`. A test feeds it a URL with a query string and user info and checks neither
appears.

## R13. COSMIC primary gene name (User Story 4)

**Today**: `COSMICFileProcessor` (lines 45–49) collects every gene name of every human
ReferenceGeneProduct for an accession, flattened, and links each that is a COSMIC
symbol.

**Decision**: take only the first gene name of each ReferenceGeneProduct (skipping one
with none), then match as today; several ReferenceGeneProducts sharing an accession
contribute their own first names (acceptance scenario 4). The spec's assumption that the
first name is the official symbol, and FR-016's counts of links removed and added, are
checked against the current release's graph database with the queries in
[quickstart.md](./quickstart.md) and reported in the pull request.

The existing seam `mapUniProtIdentifiersToCosmicGeneNames` receives gene names already
flattened per accession (`COSMICFileProcessor.java:45-49`), so tests through it could
pass on the old code. The change adds a seam that receives each ReferenceGeneProduct's
own ordered gene names (or mocks the graph session statically, as
`MockGraphDatabaseSession` does), and the tests go through it.

#20 also suggested joining on the file's HGNC_ID, which would keep correct
synonym-only links. It was not chosen (spec, decision on synonyms) and stays open as an
alternative.

## R14. Testing approach

- HTTP behaviour against a local `com.sun.net.httpserver.HttpServer`, as
  `BasicFileRetrieverConcurrencyTest` and the ZINC and GtoPdb tests already do; a raw
  `ServerSocket` for the cut-short chunked body.
- The run logic (attempts, report, exit status, `-r` checking, insertion skipping) moves
  out of `Main` into classes that take the retriever and creator factories as
  arguments, so tests use fakes and never touch the network or a graph database.
- The pair check is tested once with fake processors, plus one parameterized test over
  every resource in `identifier-resources.json` that it has a minimum.
- Each new test is first run against the code without its change and seen to fail
  (SC-006); the pull request says so.
- Java source level stays 1.8 (the `pom.xml` setting), so no `var` or `List.of` in new
  code.

## R15. The release pipeline (decided 2026-12-25)

**Finding** (review of #44): production never runs `-d -i` together.
`Jenkinsfile-Downloads:37` runs `--downloads` only, then the download verifier, which
fails the job when a file is missing (R20). `Jenkinsfile-Insertion` refuses to
start unless the last download build succeeded (`:40`), then runs
`--insertions --resources <one>` in a separate JVM per resource, with a graph backup
before each (`:174-188`); the first failing step stops the loop, and the job can be
resumed from a resource.

**Decision** (the user's choice): no Jenkinsfile change for failures (one for where
the insertion job reads its files, below). A failed download makes the
run exit 1, so the download job fails before its review and archive stages, and the
insertion job refuses to start: the release waits until the failure is fixed and the
downloads run again (fresh files are skipped, so a rerun only fetches what failed).
In the insertion job, a refused or failed resource fails its step and stops the job;
recovery is below. FR-008, FR-023 and FR-024
still apply within one run (a manual `-d -i`).

**Consequences** (decided by the user after the second, third and fourth reviews of #44):

- **ZINC15** (#38): the 8 ZINC15 resources fail every download, so their files are
  missing and the verifier already stops the release (R20). The 6 that also check each
  ZINC15 listing while processing (`ZincFileProcessorHelper`, which fails behind the
  CAPTCHA, `ZincFileProcessorHelper.java:330-333`, where a CAPTCHA redirect throws) would also fail at insertion every
  release, and one of them, ZincWorldDrugs, is last in the insertion job's sorted order
  (`Main.java:125-129`), so the job could never finish. They are removed from
  `identifier-resources.json` in a pull request that merges before the next release;
  their classes stay. ZincTarget and ZincSubstances stay (changed 2026-12-28, the
  user's decision): the release team has asked ZINC for automated access without the
  CAPTCHA (an API key or an FTP server). If there is none by the next release, the
  release uses the old files, the last good copies from an earlier release's S3
  folder, put in the download job's `downloads` folder (the `downloadDirectory` in the
  Jenkins `Config` credential) before the download run, or, as a last resort, skips the
  two resources by removing them from `identifier-resources.json` in a reviewed pull
  request for that release. The download job deletes its `downloads` folder after
  archiving (`Jenkinsfile-Downloads:102-111`, after #52), so old files are put back
  before each run. An old file whose copy is under 3 whole days old and passes ZINC's
  format check (`ZincBasicFileRetriever.shouldDownloadFile`, which checks the first line
  only) is not fetched, and counts as fresh; being the same file as before, it passes
  the verifier. Because nothing else checks such a file, the old-file route is tried
  once before the next release, each release that uses old files records the release
  they came from and their size and SHA-256, the summary lists downloads skipped as
  fresh (FR-006), and the two minimums are set from the files the release uses. The
  procedure goes in the README (T022).
- **Where the insertion job reads its files** (the user's answer, 2026-12-27): the
  insertion job copied `addlinks-downloads-v<release>.tar.gz` from S3 and unpacked it
  into `/tmp/add-links-downloads`, but nothing creates that tarball: it is a holdover
  from the old insertion job. The download job uploads its `downloads` folder file by
  file (`aws s3 cp --recursive`, `Jenkinsfile-Downloads:109`), with its listing for the
  next release, `files_and_sizes.txt`, beside them (`:80`, uploaded after the files from
  #52, `:109-110`). That upload never
  deletes, so the S3 folder can also hold an earlier run's file for a resource whose
  download then failed. `Jenkinsfile-Insertion` is changed, in its own pull request
  (#52, task T023), to copy those files into a `downloads` folder in its workspace
  (`:68-72`), which is the `downloadDirectory` its `Config` file gives the jar, as in
  the download job; the setup stage fails if the credential says otherwise. It
  deletes the folder first and copies afresh on every run, a resumed one included,
  never reusing a folder left by a failed run. It keeps only the files the download
  job's last run listed, deleting the rest, and fails before any graph backup if the
  listing is missing or empty or a listed file is missing or has another size
  (`:80-85`). The listing proves less than "this run's downloads": it names what was
  in the download job's own `downloads` folder, by size, so a file kept there from an
  earlier failed build, after a download that failed and was only logged, is listed
  and inserted; User Story 2 makes such a failure fail the download job. It logs the S3 folder's contents on each run (`:63`), and its archive
  stage deletes the folder (`addlinksFolder`, `:220-227`).
- ComplexPortal SARS (#45) fails at insertion, not download, and stops the insertion
  job already today; this feature does not change that. It is not last in the order,
  so resuming after it works.
- **Recovery in Jenkins**: restore the failed resource's backup and resume from it. A
  resumed insertion copies the downloads from S3 again, so it inserts what the
  download job last uploaded.
- **A download that keeps failing** (decided 2026-12-28 by the user, from finding H2 of
  a review of #44): the release manager, after fixing a moved URL or format in a
  reviewed pull request, or waiting out a short outage, carries over the last good copy
  of each failed file from the newest release's S3 folder that has it, and skips the
  resource for that release only if none does; each carried-over or skipped resource
  is recorded in the release notes (with, for a file, its release of origin, size and
  SHA-256) and in an issue. The copy is fresh, so it is not fetched; being the same
  file, it passes the verifier (R20) and the minimum pair count (R11). Checked: every
  retriever reaches `SingleRetriever.downloadFileIfNeeded`, which checks freshness
  before downloading (`SingleRetriever.java:29-40`), the BioMart ones behind EnsEMBL
  and OtherIdentifiers included; ZINC and Guide to Pharmacology add a format check
  (`ZincBasicFileRetriever.java:37-38`, `GuideToPharmacologyFileRetriever.java:72-73`)
  and delete the old file only when they download. The full procedure is in the spec
  (Assumptions, "A download that keeps failing") and contracts/cli.md.
- **Recovery from a manual `-d -i` run**: there is no per-resource backup, so take a
  backup of the whole graph first and restore it whole after a failed insertion.
- **A resource refused by the pair check, or that fails at insertion every time**
  (ComplexPortal SARS): restoring and resuming from it fails again. After restoring its
  backup the release team either:
  - (a) skips it, resuming from the next resource, and opens an issue: the default
    for a single resource. If it is the last resource, there is nothing to resume
    from: the job is finished by hand, archiving its `reports` and deleting its
    `downloads` folder as the archive stage would (`Jenkinsfile-Insertion:220-227`),
    and deleting the last `graph.db.before.addlinks.<resource>.<release>` dump, which
    the job would have deleted. The build stays marked failed; nothing found
    downstream reads it;
  - (b) lowers its minimum in a pull request, if the resource genuinely shrank. The
    insertion job builds the jar from the repository (`Jenkinsfile-Insertion:111`), so
    the release then takes everything else merged by then; the pull request gets the
    full CLAUDE.md review while the release waits;
  - (c) gets a good file through the download job (decided 2026-12-28 by the user, from
    finding M1 of a review of #44), then resumes from the resource: the resumed job
    copies it. A file uploaded to S3 by hand would not work: since #52 the insertion
    job's setup fails on any file whose size differs from the download job's
    `files_and_sizes.txt`, and editing that listing by hand would let the file skip
    the verifier and become the next release's baseline. So, in the download job's
    workspace:
    1. a finished download job deleted its `downloads` folder, so a rerun would fetch
       every resource again (hours, for the UniProt files). Copy back from this
       release's S3 folder only the files its `files_and_sizes.txt` lists, not leftovers
       from earlier runs (`while read -r size path; do aws s3 cp
       "<folder>/${path#downloads/}" "$path"; done < files_and_sizes.txt`). The copies
       are fresh, so the rerun does not fetch them;
    2. delete the refused resource's files, then either put a good file in their place
       (one carried over from an earlier release, as in "A download that keeps
       failing", or one obtained some other way, recorded the same way) or leave them
       out so the rerun fetches them, if the source has been fixed;
    3. run the download job again: its verifier checks every file against the previous
       release, and it writes and uploads a new listing after the files.

**Alternatives**: a failed-resources list archived by the download job, which `-i`
would refuse, with the download job marked unstable; or a separate spec for the
Jenkinsfiles. Not chosen.

## R16. Checking insertion writes (FR-028)

**Finding**: the creators send their write queries with `session.run(...)` and drop the
result (`DatabaseIdentifierReferenceCreator.java:58`,
`ReferenceSequenceReferenceCreator.java:80`, `OtherIdentifiersCreator.java:88`). With
the 4.x driver a failure may surface only on the session's next query, which belongs to
the next resource in a single run, or not at all before `System.exit`.

**Decision**: call `consume()` on each write result inside the creators, so a failure
is thrown for the resource that caused it, and close the session and driver before the
run exits. Only after that is an insertion recorded as `SUCCEEDED`. Making insertion
repeatable and counting what it wrote is left to spec 002 (review of 2026-12-24).

**Limit**: some graph-node classes keep static caches (`DatabaseIdentifier`,
`ReferenceSequenceFactory`, `ReferenceSequenceReferenceCreator`). Within one JVM
that inserts several resources, a cache can hold a node made for a resource whose
insertion then failed. In production each resource runs in its own JVM (R15), so this
only affects a manual run with several resources; it is left to spec 002 (#50).

**Shared session**: the UniProt retrievers read accessions through the one shared
graph session from inside the parallel download stream. The 4.x driver's session is
not thread-safe. This feature does not change that; it is recorded here and left to
spec 002, since it predates this feature and no failure from it has been seen.

## R17. Timeouts (FR-026)

**Finding**: the UniProt `curl` calls have no `--max-time`
(`UniProtMapperRetriever.java:130`, `:147`, `:170`), the FlyBase listing uses
`URL.openStream()` with no timeouts (`FlyBaseFileRetriever.java:85`), and the Pharos
GraphQL requests set none (`PharosTargetsFileRetriever.java:63-77`, and the Ligands
one). One server that accepts a connection and never answers would hold the parallel
download step, and so the summary and the exit status, forever. Issue #31 asks for this.

**Decision**: two minutes to connect and two minutes between reads, as
`BasicFileRetriever` already uses, for FlyBase and Pharos; for each UniProt curl call
`--connect-timeout 120`, with `--max-time 60` on the submit and status requests (which
in effect also limits their connecting to 60 seconds) and `--max-time 600` on the
results request (R9). A timeout is a failed attempt like any
other.
The FlyBase and Pharos timeouts are fields the tests can set to a second, so the
"never answers" tests run quickly; there are tests for FlyBase, PharosTargets and
PharosLigands.

## R18. Unexpected errors and the exit status

An uncaught exception from `main` also exits 1, the same as "a resource failed". So
`Main.main` catches anything `RunCommand` did not handle, logs it, and exits 3, keeping
1 for resource failures and 2 for usage errors (contracts/cli.md). `RunCommand` never
sees such an exception, so the test cannot be in `RunCommandTest`: `Main` gets a small
`static int exitStatusFor(Callable<Integer> run)` that returns the run's status, or 3
after logging an exception, and `MainTest` tests it. Argument parsing (JCommander,
`Main.java:51-54`) moves inside it too, and a `ParameterException` (an unknown
option, say) returns 2, a usage error, instead of escaping as 1.

## R19. Waiting between attempts (FR-029)

**Finding** (second review of #44, and #34): retries start at once, so a server that
is down for a minute, or rate-limits, fails all 4 attempts in seconds.

**Decision** (the user's choice): after each round, the resources that failed wait
before their next attempt: 1 minute before the second, 5 before the third, 15 before
the fourth: 21 minutes of waiting for a resource that always fails, on top of three
more attempts of the slowest failing one (for a UniProt-mapped resource, its whole
download; R9's batch retries make that rarer). Resources that
succeeded do not wait, and the wait is logged with the resources it is for. The
waits are a list `RunCommand` takes as an argument (production passes 1, 5, 15
minutes), so tests pass zeros and stay fast, and a test checks the production list.

**Alternatives**: jittered exponential backoff: not needed for one run a release
with a handful of resources failing at once.

## R20. The download verifier (User Story 7, decided 2026-12-28)

**Finding** (finding H1 of a review of #44, checked here against the code): after
`--downloads`, `Jenkinsfile-Downloads` copies the previous release's
`files_and_sizes.txt` into its workspace and runs `graph-add-links-verifier`
(`Jenkinsfile-Downloads:44-55` on `main`). `Verifier.run` exits 1, failing the job
before its review and archive stages, if:

- a file named by a `localName` is missing from `downloads` (`getMissingFiles`); or
- a file is smaller than its listed size by any amount
  (`TooSmallFile.currentFileIsSmaller`).

The size check never fires. `TooSmallFile.getExpectedFileNameToSizeMap` keys each line
by its second column with `./` removed, `downloads/hgnc.txt`, while
`getExpectedFileSize` looks up the file's bare name, `hgnc.txt`, finds nothing, and
takes 0 as the expected size. The download job has written its listing as
`<size> downloads/<path>` since the listing was added (`find downloads/ ...`, ebca43c,
2024-11-25). Checked by running `currentFileIsSmaller` on a 1-byte file listed at 100
bytes: `false`; with the line written `100 ./a.txt` instead: `true`. So today the
verifier fails only on a missing file.

Also in the verifier: a line is split on any whitespace, so a path with a space breaks
it; `Collectors.toMap` throws on a repeated name; `getCurrentFileSize` takes 0 for a
file it cannot read; the listing is read again for every file; and `Utils` fetches the
listing from a hardcoded `reactome` bucket when it is not already in the working
directory.

**What this changes in this spec**:

- In Jenkins, a failed download already fails the download job, through the
  missing-file check: the archive stage deletes `downloads`, so each build starts
  empty, and a resource whose download failed has no file. User Story 2's exit 1 adds:
  - a failed download whose old file is still there passes the verifier unless it
    shrank: a file kept from an earlier failed build, or one skipped as fresh;
  - runs by hand have no verifier;
  - the summary gives the reason, which the verifier cannot.
- The ZINC15 files cannot be downloaded (#38), so they are missing and the verifier
  already stops the release, whatever User Story 2 does (R15).
- FR-022 and R11 chose a fixed minimum over comparing with the previous release. The
  verifier is that comparison, for file sizes; the two do different jobs. The verifier
  checks every file's size before anything is uploaded. The minimum pair count checks
  content at insertion, in every `-i` run, including a file of the right size that maps
  nothing (an error page as large as the data, or a moved column).

**Decision** (the user's): the verifier fails on a missing file, as today, or on a file
more than 10% smaller than the same file in the previous release's listing, a
percentage that can be changed (User Story 7, FR-031 to FR-033). Read as: a file below
90% of its previous size fails.

- **Matching**: a listing line names a file by its path under the download directory:
  `downloads/<path>` as the download job writes it, or `./<path>`. The file is looked up
  by that path, so files in subfolders (`biomart/…`) are compared with their own line.
- **Nothing to compare**: a file not in the listing (new this release), or listed at 0
  bytes, passes if present.
- **A bad listing fails**: a listing that cannot be read, or has a line that is not a
  size and a path, fails the verifier, saying so; so does a repeated path. Today any of
  these either throws or compares against nothing.
- **The percentage**: an option of the verifier, `--max_decrease_percent`, 10 by
  default, from 0 to 100. `Jenkinsfile-Downloads` passes it from a new job parameter,
  `MAX_DECREASE_PERCENT`, default 10, so a release with a file that genuinely shrank can
  run the job again with a larger value once it has been looked into.
- **Size 0 on a read error**: a file that exists but cannot be sized fails, rather than
  counting as 0 bytes.
- **Before merging**: the new verifier is run on the release server against the last
  release's downloads and the listing before it (quickstart §2, "Verifier sizes"), and
  each file more than 10% smaller is looked into, so the change does not start stopping
  releases on files that genuinely shrank.

The insertion job's listing check from #52 reads the same listing, for this release's
files and sizes rather than the previous release's; it is unchanged.

**Alternatives**: a percentage per resource in `identifier-resources.json`: not chosen
for now; one default, changed for a release by the job parameter, until a resource
needs its own. Comparing link counts with the previous release: left to T069 and spec
002 (#50).
