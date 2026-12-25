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

**Decision**: add a `checkResponse` step at the start of
`BasicFileRetriever.transferResponseBody`, so every retriever that copies a response
through it is covered (the shared download, `AuthenticationBasicFileRetriever`, COSMIC's
authenticated download). It refuses any status but 200 with an `HttpStatusException`
(so `DownloadFailures` keeps treating 503 as "service unavailable"), and for a 3xx names
the status and the redirect's host only (FR-002), never its path, query string or user
info. The existing ZINC helper `ZincBasicFileRetriever.describeRedirect` (host and path)
moves to a shared place (R12) and gives the host only for the shared download. 206 is not accepted: no download asks for a range.

**Alternatives**: checking the content type for HTML as ZINC and GtoPdb do. Rejected
for the shared download: several resources serve legitimate files with odd content
types, and the spec puts per-resource content checks out of scope. Turning off redirect
following everywhere: rejected, as resources whose hosts redirect today (same protocol)
would start failing; only the unfollowed case is a gap.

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
can close. User Story 6's minimum pair count is what catches such a short file.
**This narrows FR-003**; the spec should say "whether the server announced its length
or sent the body in chunks" (see plan, "Spec changes proposed").

## R3. Which downloads have their own HTTP handling (FR-005)

| Download | Status check today | After this feature |
|---|---|---|
| `BasicFileRetriever` (and FlyBase's `RegexNameBasicFileRetriever`, Pharos subclasses' file part) | none (4xx/5xx by JDK) | R1 check |
| `AuthenticationBasicFileRetriever`, COSMIC | COSMIC checks its signed-URL request | R1 check on the file transfer |
| `GuideToPharmacologyFileRetriever` | 200 only, redirects off, HTML refused | unchanged |
| `ZincBasicFileRetriever` | 200 only, HTML refused | unchanged |
| Pharos (GraphQL) | 200 only | unchanged |
| BioMart (`EnsEMBLBioMartUtils`) | 200 only, redirects followed on purpose | unchanged |
| UniProt mapping (`UniProtMapperRetriever`) | none: runs `curl` without checking its exit status | R9 |
| `SelfReferringUniProtRetriever` (UCSC) | no HTTP; reads the graph database | R8 |

FlyBase first fetches a listing page to find the current file name; that fetch is
audited in its task and given the R1 check if it reads the body itself. No exception
to FR-005 is planned.

## R4. Recording failures while resources download in parallel (FR-009)

**Today**: `Main.retrieveResources` adds failed names to a `LinkedHashSet` from inside
`parallelStream().forEach`, which is not thread-safe: two failures at once can lose one
or corrupt the set.

**Decision**: a `RunReport` that holds one outcome per resource in a
`ConcurrentHashMap`, written once per attempt by the thread that ran it, and read only
after the stream has finished. Tests run many failing resources in parallel at least 100
times (SC-003).

**Alternatives**: `Collections.synchronizedSet` would fix the race but not keep the
reason for each failure, which FR-006 needs.

## R5. Number of attempts (FR-010)

**Today**: the first call has `attemptNumber` 1 and retries while
`attemptNumber <= 3`, so a resource that always fails is tried **4 times** (once, then
3 retries), and the log line says "attempt 1 of 3" for what is the second attempt.

**Decision**: keep 4 attempts, and make the log say so plainly ("attempt 2 of 4").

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
`<localName>.*.part` siblings left by a killed run (only those matching its own name).
A failed download now leaves the previous file and its old modification time, so the
2-day freshness rule re-downloads it on the next run (FR-019) with no change to that rule.

**Alternatives**: a temp directory elsewhere: rejected, as a move across file systems
is not atomic. `Files.createTempFile`: rejected already in #18 (it makes the file 0600).

## R9. A UniProt mapping batch that fails silently

**Today**: `submitQuery`, `jobFinished` and `getJobResults` run `curl -s` with
`Runtime.exec` and never check its exit status or the HTTP status. An error answer to
the results request is read as "no pairs" and the file is written as if complete, so
the file is short with no error, which User Story 5 is meant to prevent.

**Decision**: run curl with `--fail --show-error` (non-zero exit on HTTP errors) and
check the exit status of every curl process; treat a job status other than `RUNNING`
or `FINISHED` (UniProt answers `ERROR` or `FAILED`) as a failure at once instead of
waiting 5 minutes. Any failed batch fails the whole download, so the previous file stays.
Replacing curl with `HttpURLConnection` was considered and left out: it changes more
than this feature needs. The curl command line carries no credentials.

## R10. Where to refuse a file that maps nothing or too little (User Story 6)

**Today**: 7 processors and 2 shared helpers refuse an empty result; about 40
processors do not. Every resource's insertion goes through one path in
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
already downloaded and prints the pair counts without inserting. It is run once on the
release server (it needs the downloaded files and, for COSMIC and the UniProt-derived
resources, read access to the graph database) and its output is pasted in the pull
request that sets the values.

User Story 6 therefore ships in two pull requests: the check with every minimum at 1
(which is FR-021 alone) and the counter; then the measured minimums.

## R12. Keeping credentials and signed URLs out of messages (FR-017)

**Finding**: `transferResponseBody`'s "Incomplete download of" message includes
`httpURLConnection.getURL()` in full; for COSMIC that is a signed URL whose query string
grants access. The new run summary would repeat such messages.

**Decision**: a small `org.reactome.utils.SafeMessages` with `describeUrl(URL)` (host and
path only) and `describe(Throwable)` (the message chain with any URL's query string and
user info removed). `describeRedirect` moves there from ZINC. The incomplete-download
message uses host and path. The run summary passes every reason through
`describe`. A test feeds it a URL with a query string and user info and checks neither
appears.

## R13. COSMIC primary gene name (User Story 4)

**Today**: `COSMICFileProcessor` (lines 44–48) collects every gene name of every human
ReferenceGeneProduct for an accession, flattened, and links each that is a COSMIC
symbol.

**Decision**: take only the first gene name of each ReferenceGeneProduct (skipping one
with none), then match as today; several ReferenceGeneProducts sharing an accession
contribute their own first names (acceptance scenario 4). The spec's assumption that the
first name is the official symbol, and FR-016's counts of links removed and added, are
checked against the current release's graph database with the queries in
[quickstart.md](./quickstart.md) and reported in the pull request.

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
