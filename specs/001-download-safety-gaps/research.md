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
(or, for OtherIdentifiers, `getSpeciesToUniProtToOtherIdentifiers()`, and for EnsEMBLGene,
EnsEMBLTranscript and EnsEMBLPeptide, `getSpeciesToUniProtToEnsEMBLIdentifiers()`, since
#57; those processors refuse `getSourceToResourceIdentifiers()`), and pass the map to the
creator, which writes then inserts.

**Decision**: one check on that path, after the map is built and before the creator is
made: count the **source-to-resource identifier pairs** (the sum of the set sizes; for
OtherIdentifiers and the three EnsEMBL resources, summed over species) and refuse when
the count is 0 (FR-021) or below the resource's minimum (FR-022), naming the resource,
its local files, the count and the minimum. Nothing is inserted for a refused resource,
because the creator is never made. The existing per-processor checks stay: they fail
earlier with more specific messages.

**Alternatives**: adding the check to each of ~40 processors: more code, more tests,
and easy to miss in a new resource. A default method on `FileProcessor`: OtherIdentifiers
and the three EnsEMBL resources do not use the common map, and processors do not know
their resource's name.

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
  release uses: from ZINC's automated access if it comes, or else carried over.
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

Line numbers in `Jenkinsfile-Insertion` and `Jenkinsfile-Downloads` below are as #52
(branch `insertion-downloads-folder`) leaves them, since US2 merges after it (T023);
on `main` they differ.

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
downloads run again (files under 3 whole days old are skipped, so a rerun soon after only fetches what
failed; after a longer wait it fetches everything again).
In the insertion job, a refused or failed resource fails its step and stops the job;
recovery is below. FR-008, FR-023 and FR-024
still apply within one run (a manual `-d -i`).

**Consequences** (decided by the user after the second, third and fourth reviews of #44):

- **ZINC15** (#38): the 8 ZINC15 resources fail every download, so their files are
  missing and the verifier already stops the release (R20). The 6 that also check each
  ZINC15 listing while processing (`ZincFileProcessorHelper`, which fails behind the
  CAPTCHA, `ZincFileProcessorHelper.java:330-333`, where a CAPTCHA redirect throws) would also fail at insertion every
  release, and one of them, ZincWorldDrugs, is last in the insertion job's sorted order
  (`Main.java:125-129`), so the job could never finish. Once they are removed (T007),
  ZincTarget is last: if its carried-over file is refused at insertion, there is
  nothing after it to resume from, and the job is finished by hand (contracts/cli.md,
  recovery). They are removed from
  `identifier-resources.json` in a pull request that merges before the next release;
  their classes stay. ZincTarget and ZincSubstances stay (changed 2026-12-28, the
  user's decision): the release team has asked ZINC for automated access without the
  CAPTCHA (an API key or an FTP server). If there is none by the next release, the two
  resources are skipped for that release, in a reviewed pull request (T022): the
  previous release has no `downloaded.txt`, so their files cannot be carried over
  (below). A later release can carry over files that a release with FR-036 recorded.
  The two minimums are set from the files a release uses.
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
  a review of #44; made explicit after the sixth review): after fixing a moved URL or
  format in a reviewed pull request, or waiting out a short outage, the release manager
  carries the file over from the previous release if its `files_and_sizes.txt` names
  it with the same size, the previous release did not carry it over itself, and it
  passes the resource's checks (with the file in place, the resource maps at least its minimum with the pair counter, User Story 6a); otherwise
  skips the resource for that release. Each is recorded in the release notes and an
  issue. Constitution I is amended to allow this (0.2.0, its own pull request).
  - **Why not "a fresh copy"**: the first version of this procedure relied on the
    copy being under 3 whole days old. It is not: the AWS CLI sets a downloaded file's
    modification time to the S3 object's (`ProvideLastModifiedTimeSubscriber`,
    `awscli/customizations/s3/utils.py:741-752`, checked in aws-cli 1.22.34), so the
    copy looks as old as the upload, the run tries to download it again, and Guide to
    Pharmacology deletes it first (`GuideToPharmacologyFileRetriever.java:80`). Nor
    should a carried-over file pass as fresh (constitution I, as amended).
  - **Decision**: a file named in `downloads/carried_over.txt` (its path, the release
    it came from, its SHA-256; written by the release manager) is never downloaded,
    whatever its age: `SingleRetriever.downloadFileIfNeeded`, which every retriever
    reaches before its freshness check (`SingleRetriever.java:29-40`; the BioMart ones
    behind EnsEMBL and OtherIdentifiers included), checks the file's SHA-256 against
    the line and logs "carried over from release R" instead of downloading; a missing
    file or a different SHA-256 fails the resource (FR-034). The run summary lists it
    under "Carried over". `carried_over.txt` sits in `downloads`, so the download job's
    listing names it and S3 keeps it with the release's files: the next release checks
    it to refuse a second carry-over in a row.
  - **What the verifier proves** (decided after the seventh review of #44): its size
    comparison proves nothing for such a file, and the SHA-256 in the line is computed
    by the same person from the same copy, so by itself it proves nothing about where
    the file came from. The verifier therefore checks each `carried_over.txt` line
    (FR-035): the release is `-r` minus 1, the size is exactly the previous listing's,
    the SHA-256 matches, the path is an expected file, and the previous release's
    `carried_over.txt` (given as `--previous_carried_over` when the previous listing
    names it) does not name it. The pair counter and the resource's processing check
    the content.
  - **The previous release downloaded it** (eighth review): `carried_over.txt` records
    only carry-overs made through it; a file put in place by hand, or carried over
    silently before this feature, leaves no trace. So the download step appends each
    file it really downloads to `downloads/downloaded.txt` (path, release, SHA-256, UTC
    time; FR-036), kept across reruns of the job within a release (the folder survives
    until the archive stage), and the verifier requires the previous release's
    `downloaded.txt` to name a carried-over file with that release and the same SHA-256
    (FR-035).
  - **Every file accounted for** (re-review at d33af7f): checking only the lines in
    `carried_over.txt` let an undeclared carry-over through, a file copied from S3 and
    touched, restored from the wrong release, or left in the workspace, shown as fresh.
    So the verifier fails every expected file that this release's `downloaded.txt`
    does not name with release `-r` and its SHA-256, and `carried_over.txt` does not
    name (FR-037). The release is in each line because the download folder can outlive
    a release in a Jenkins workspace whose build failed before archiving; the download
    step reads it from a new `releaseNumber` key in `config.properties` (the user's
    choice over a command-line option), and `Jenkinsfile-Downloads` checks it matches
    the release being built, as #52 checks `downloadDirectory`.
  - **Rejected and why**: a list of fresh files, since a rerun within a release makes a
    file it really downloaded look fresh. A release before FR-036 has no record, and nothing else can
    stand for one (ninth review, checked in the code): `Main` logs "Downloading X"
    and "Completed XFileRetriever" whether the file was downloaded or skipped
    (`Main.java:135-163`), `SingleRetriever.downloadFileIfNeeded` and the retrievers
    log nothing about it, and S3 times are reset by every successful build's upload.
    So no file is carried over from such a release (the user's decision): for the
    next release, ZincTarget and ZincSubstances are skipped unless ZINC gives
    automated access.
  - **Not before User Story 2** (seventh review): today `Main` logs a failed download
    and exits 0 (`Main.java:136-152`, `:85`), so a carried-over file whose SHA-256
    differs, or a file copied in without a line, would pass unseen. Carry-over is used
    only once User Story 2, User Story 6a (T050 to T059: the check, a minimum of 1, and the
    pair counter; review of #54), FR-034 (T078, after T018 and T020) and FR-035 (T081) have merged; until then the
    resource is skipped.
  - **Who reports it** (seventh review): `RunCommand` reads `carried_over.txt` once
    and records as `carriedOverFiles` each of a resource's files named there;
    `SingleRetriever` only skips and checks. Both, and the verifier, read the record
    files through one parser, `org.reactome.utils.DownloadRecords`, which T081 adds
    (US7 merges first) and T078 reuses (eighth review).
  - **Runs by hand**: `SingleRetriever` honours any `carried_over.txt` it finds,
    whatever release it names; only the verifier checks the release. A leftover
    `carried_over.txt` is removed before a run by hand (T077).
- **Recovery from a manual `-d -i` run**: there is no per-resource backup, so take a
  backup of the whole graph first and restore it whole after a failed insertion.
- **A resource refused by the pair check, or that fails at insertion every time**
  (ComplexPortal SARS): restoring and resuming from it fails again. After restoring its
  backup the release team either:
  - (a) skips it, resuming from the next resource, and opens an issue: the default
    for a single resource. If it is the last resource, there is nothing to resume
    from: the job is finished by hand, archiving its `reports` and deleting its
    `downloads` folder as the archive stage would (`Jenkinsfile-Insertion:220-227` as #52 leaves it),
    and deleting the last `graph.db.before.addlinks.<resource>.<release>` dump, which
    the job would have deleted. The build stays marked failed; nothing found
    downstream reads it;
  - (b) lowers its minimum in a pull request, if the resource genuinely shrank. The
    insertion job builds the jar from the repository (`Jenkinsfile-Insertion:111` as #52 leaves it), so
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
       release's S3 folder only the files its listing names, not leftovers from earlier
       runs, failing on any error, and `touch` each: the AWS CLI gives a copy the S3
       object's time, which may be over 3 days old (above). These are this release's
       own files, so marking them fresh carries nothing over:

       ```bash
       set -e
       folder=$S3_RELEASE_DIRECTORY_URL/<release>/add_links/downloads/data
       aws s3 cp "$folder/files_and_sizes.txt" listed.txt
       while read -r size path; do
         aws s3 cp "$folder/${path#downloads/}" "$path" </dev/null
         touch "$path"
       done < listed.txt
       ```
    2. delete the refused resource's files, then either carry a file over in their
       place, under the rules and with the `carried_over.txt` line of "A download that
       keeps failing", or leave them out so the rerun fetches them, if the source has
       been fixed. A file shared with other resources (the 15 that
       `SharedLocalFileConfigurationTest` checks, such as `gtp-ligands.csv` for
       GTPLigands and PharmacoDB, or the `biomart/` files for EnsEMBL and
       OtherIdentifiers) changes for all of them: those already inserted from the old
       copy are not inserted again, and the release notes say which file they used;
    3. run the download job again: its verifier checks every file against the previous
       release, and it writes and uploads a new listing after the files. If this run
       fails, the last download build is red, and the insertion job refuses to start,
       so no resume (not even option (a)) works until a download build succeeds again:
       repair and rerun it first.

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
`static int exitStatusFor(String[] args, ToIntFunction<Main> run)` that returns the run's status, or 3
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
`<size> downloads/<path>` since its command was fixed (`find downloads/ ...`, 7df97a3,
2025-10-23; ebca43c, 2024-11-25, added it with quotes Groovy could not parse). Checked by running `currentFileIsSmaller` on a 1-byte file listed at 100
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

**Decision** (the user's, refined after the sixth review of #44): the verifier fails on
a missing or empty file, or on a file more than 10% smaller than the same file in the
previous release's listing; a file that genuinely shrank can be allowed more, by name,
for one run (User Story 7, FR-031 to FR-033; carried-over files, FR-035; every file accounted for, FR-037). Read as: a file below 90% of its previous
size fails; the test is `size × 100 < listed × (100 − p)` in whole numbers, so a file
exactly 10% smaller passes.

- **Matching**: a listing line names a file by its path under the download directory:
  `downloads/<path>` as the download job writes it, or `./<path>`. The file is looked up
  by that path, so files in subfolders (`biomart/…`) are compared with their own line.
  A line with any other prefix is malformed, and a listing that names none of the
  expected files fails (seventh review): otherwise a renamed folder would make every
  file "new" and pass, which is how today's check has never fired. #52's insertion
  check refuses such lines too.
- **Nothing to compare**: a file not in the listing (new this release), or listed at 0
  bytes, passes if present.
- **The listing is named, never found**: a required option, `--previous_listing
  <path>`; without it the verifier refuses to start. The fallback that fetches a
  listing from a hardcoded `reactome` bucket (`Utils.downloadAddLinksFilesAndSizesListFromS3`)
  is removed, and so is reading whatever `files_and_sizes.txt` is in the working
  directory, which in a run by hand could be the release's own listing, so that every
  file matched itself. `Jenkinsfile-Downloads` copies the previous listing to
  `previous_files_and_sizes.txt` and passes that, so it is never confused with the
  listing the job writes later. When that listing names `carried_over.txt` or
  `downloaded.txt` (as `downloads/<name>` or `./<name>`, as the verifier reads them),
  the job removes any copy a previous build left, copies it as `previous_<name>`, and
  passes `--previous_carried_over` or `--previous_downloaded` (FR-035).
- **A bad listing fails**: a listing that cannot be read, or has a line that is not a
  size and a path, fails the verifier, saying so; so does a repeated path. Today any of
  these either throws or compares against nothing.
- **A file allowed to shrink more**: `--allow_decrease <path>=<p>`, repeatable, `p` a
  whole number from 0 to 99 (below 10 is stricter), for the file at `<path>` under the
  download directory, which must be an expected file, given once; every other file
  keeps 10%. `Jenkinsfile-Downloads` checks each pair in Groovy against
  `/^[^=\s]+=[0-9]{1,2}$/` and passes the pairs through `withEnv`, never interpolated
  into an `sh` string, which would run the parameter as shell before any check
  (eighth review; constitution IV: the job holds AWS credentials). `Jenkinsfile-Downloads` passes them from a new job
  parameter, `ALLOWED_DECREASES` (`<path>=<p>` pairs separated by spaces, empty by
  default), so a release with a file that genuinely shrank runs the job again allowing
  that file only, once it has been looked into; the release notes record each
  allowance and why. One percentage for the whole run, or one up to 100, was rejected
  after the sixth review: raising it for one file would raise it for all, and 100 would
  turn the check off.
- **Size 0 on a read error**: a file that exists but cannot be sized fails, rather than
  counting as 0 bytes.
- **Before merging**: the new verifier is run on the release server against the last
  release's downloads and the listing before it (quickstart §2, "Verifier sizes"), and
  each file more than 10% smaller is looked into, so the change does not start stopping
  releases on files that genuinely shrank.

The insertion job's listing check from #52 reads the same listing, for this release's
files and sizes rather than the previous release's; it is unchanged.

**Alternatives**: a percentage per resource in `identifier-resources.json`: not chosen
for now; one default, with allowances per file for a run, until a resource needs its
own. A single percentage for the run: rejected (above). Comparing link counts with the previous release: left to T069 and spec
002 (#50).
