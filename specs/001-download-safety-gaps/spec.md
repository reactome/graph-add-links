# Feature Specification: Close download and linking safety gaps

**Feature Branch**: `001-download-safety-gaps`

**Created**: 2026-12-22

**Status**: Draft

**Input**: User description: "Fix four existing safety gaps in graph-add-links that can produce wrong or stale cross-reference links or hide failures. (1) COSMIC gene matching: link a human UniProt ReferenceGeneProduct to COSMIC only when its primary (first) gene name is a COSMIC gene symbol, not through synonyms (today TADA2A is linked via its synonym ADA2, which COSMIC uses for a different gene). This part is done last, after PR #20 (COSMIC genes file) merges, because it changes COSMICFileProcessor, which that PR rewrites. (2) Error pages saved as the file: a download whose HTTP status is not success, a redirect that is not followed, or a chunked response that ends early must not be saved as the resource's file; the previous good file stays. (3) Failed refreshes not reported: when a resource fails to download, the run must report it and end with a non-zero exit status instead of only logging and exiting 0; the list of resources to retry, filled from a parallel stream, must be thread-safe. (4) Unchecked -r resource names: an unknown resource name given with -r must be refused up front with a message listing the valid names, instead of a ClassNotFoundException."

**Extended 2026-12-24** with the rest of issue #26 (User Stories 5 and 6): every
download is written in full or not at all, and every resource refuses a file that maps
nothing or far too little.

**Extended 2026-12-28** from a review of #44 (User Story 7): the download verifier that
Jenkins runs after every download refuses a missing file, as today, and a file that
shrank by more than 10% since the previous release, which today it never does.

The first four gaps (User Stories 1–4) were found while reviewing PR #20 and are listed
as follow-ups in its description. The last two (User Stories 5 and 6) come from issue
#26. All but one break constitution principle I ("A wrong link is worse than a missing
one"): COSMIC synonym matching makes wrong links, and error pages, unreported failed
refreshes, partly written downloads and files that map nothing let a stale or broken
file be used without anyone being told. Unchecked `-r` names only give a confusing error.

## Clarifications

### Session 2026-12-24

- Q: When a resource's file maps some links but suspiciously few, what number should
  decide that it is "too few" and refuse it? → A: A fixed number per resource, stored
  with the resource (as Orphanet's 1,000 pairs), set well below today's count (about
  half of it), and changed by hand when a resource genuinely shrinks.
- After planning (research.md R2, R5, R10), agreed with the user: FR-003 narrowed to
  bodies with an announced length or in chunks; FR-010 states the 4 attempts; SC-008
  tests the one central check instead of each resource separately.
- After `/speckit-analyze`, agreed with the user: FR-024 added (one resource's failed
  processing or insertion no longer stops the others); User Story 6's Independent Test
  and scenario 1 aligned with SC-008; an edge case records that every minimum is 1 until
  the measured minimums are set.

### Session 2026-12-25

From the adversarial review of #44.

- Q: Production runs downloads and insertions as separate Jenkins jobs, one resource per
  insertion run, so FR-008, FR-023 and FR-024 never apply there. How should the release
  pipeline handle a failed download? → A: The download run exits 1 and the release
  stops: the download job fails before archiving, and the insertion job refuses to start
  until the failure is fixed and the downloads are run again. No Jenkinsfile change.
  Resources whose download fails on every run (the 8 ZINC15 resources behind a CAPTCHA,
  #38) would stop every release; see the next two answers. The two ComplexPortal SARS resources (#45) fail at
  insertion, not download, and already stop the Jenkins insertion job today.
- Q: The second review of #44 found that the 8 ZINC15 resources fail every download, so
  the first release after User Story 2 merges will stop at the download job. Accept
  that, or change the plan? → A: Accept the stop. The release team is told in the User
  Story 2 pull request; the resources are removed from `identifier-resources.json` in a
  code pull request, or #38 is fixed, before the release can go on. (Replaced on
  2026-12-26, below.)
- Q: Attempts run back to back, so a server that is down for a minute fails all 4.
  Back off between attempts? → A: Yes, in User Story 2: wait before each retry of a
  resource that failed, 1, then 5, then 15 minutes (FR-029).
- Q: The client follows a same-host https redirect to a login page that answers 200, so
  the page is saved (#22). How should the shared download treat such answers? → A: It
  refuses an answer whose content type is HTML, unless the resource's download entry
  says HTML is expected (FR-025).
- Also from that review: insertion write results are checked (FR-028), downloads have
  timeouts (FR-026), duplicate `-r` names are refused (FR-027), and several statements
  about today's code were corrected.

### Session 2026-12-26

From the third adversarial review of #44.

- Q: Nothing unblocks the release once the ZINC15 downloads start failing it. How is
  it unblocked? → A: The release team downloads the ZINC15 files by hand until #38 is
  resolved; the resources stay in `identifier-resources.json`. (Changed after the fourth
  review, below.)
- Q: One failed UniProt batch fails the whole attempt, and every retry redoes all the
  batches. Retry a batch first? → A: Yes: a failed batch is tried up to 3 more times,
  after 10, 30 and 90 seconds, before the download fails (FR-030).
- Q: The pair check counts pairs before they are matched to the graph, so a file whose
  identifiers match nothing can pass and insert zero links. → A: Record it as a known
  limit, reword SC-009, and follow it up in spec 002 (#50).
- Q: What does the release team do when the insertion job refuses a resource on the
  pair check? → A: Document the three options (skip it by resuming from the next
  resource; lower its minimum in a reviewed pull request; run the downloads again),
  with skipping as the default for a single resource, plus a follow-up issue.

From the fourth adversarial review of #44.

- Q: The insertion job goes through resources in sorted order, and the last,
  ZincWorldDrugs, is one of the 6 ZINC15 resources that fail at insertion while ZINC15
  is behind its CAPTCHA, so there is nothing to resume from and the job can never end.
  What happens to them? → A: The 6 that check ZINC15 listings are removed from
  `identifier-resources.json` until #38 is fixed. ZincTarget and ZincSubstances stay,
  from files downloaded by hand (Assumptions, "Release pipeline"). (Changed on
  2026-12-28: no hand download; see that session.)
- Q: Where does the download job save its files? → A: `downloadDirectory` in the
  Jenkins `Config` credential is `downloads`. What creates
  `addlinks-downloads-v<release>.tar.gz`, which the insertion job unpacks, is not
  known; it is found out before User Story 2 merges. (Answered on 2026-12-27, below.)

### Session 2026-12-27

- Q: What creates `addlinks-downloads-v<release>.tar.gz`, and how does the insertion
  job's jar find the downloaded files? → A: Nothing creates it; it is a holdover from
  the old insertion job. `Jenkinsfile-Insertion` is changed to copy the files the
  download job uploads to S3 into a `downloads` folder in its own workspace, which
  is the `downloadDirectory` its `Config` file gives the jar, and its archive stage
  sets `addlinksFolder` to `downloads` (Assumptions, "Release pipeline").

### Session 2026-12-28

From a review of #44 (finding H1): the spec left out the download verifier, which
Jenkins runs after every download (research R20).

- Q: The verifier fails the download job on a missing file and is meant to on any file
  smaller than last release's, though its size check never matches a file. What should
  it do? → A: Fail on a missing file, or on a file more than 10% smaller (by default)
  than the same file in the previous release (User Story 7). Read as: a file below 90%
  of its previous size fails; the 10% can be changed.
- Q: The ZINC15 files are missing, so the verifier already stops the release, whatever
  User Story 2 does. What happens to ZincTarget and ZincSubstances? → A: The release
  team has asked ZINC for a way to download without the CAPTCHA (an API key or an FTP
  server). If there is none by the next release, the release uses the old files or, as
  a last resort, skips the two resources. This replaces downloading them by hand
  (Assumptions, "ZINC15"). *(Changed by the sixth review, below: "old files" means
  the previous release's, carried over under the rules there.)*

From the same review (finding H2): no way was written down to finish a release when a
resource other than ZINC keeps failing to download.

- Q: When a resource still cannot be downloaded at release time because its server is
  down (not because its URL moved), what does the release do by default? → A: Use the
  last release's file if an earlier release's S3 folder has it; skip the resource for
  that release only if none does (Assumptions, "A download that keeps failing").
  *(Changed by the sixth review, below: only the previous release's file, never two
  releases in a row, recorded in `carried_over.txt`.)*
- Q: Who decides to carry a file over or skip a resource? → A: The release manager,
  who records it in the release notes and an issue.

From the sixth adversarial review of #44 (agent, on 2b9c1ee):

- Q: Carrying a file over conflicts with constitution I ("a download that may be stale
  is refused, never inserted"). Keep it or drop it? → A: Keep it, and amend principle I
  in its own pull request (constitution 0.2.0, #54): an
  explicit carry-over of the file the previous release downloaded and listed, never two
  releases in a row, once it passes the resource's checks, shown as carried over and
  recorded (Assumptions, "A download that keeps failing"; FR-034).
- Q: How does the verifier let through a file that genuinely shrank? → A: Per file:
  the 10% limit stays for every file, and the download job takes a list of files
  allowed to shrink more, each with its own percentage below 100, recorded in the
  release notes (FR-032).
- Q: Where does the verifier get the previous release's listing? → A: From a required
  option naming the file; no other source (FR-033).

From the seventh adversarial review of #44 (agent, on 3efa269):

- Q: The carry-over rules were only checked by hand. How are they enforced? → A: The
  verifier checks `carried_over.txt`: the release is the one before, the size is
  exactly the previous listing's, the SHA-256 matches, the path is an expected file,
  and the previous release's `carried_over.txt` does not name it (FR-035).
- Q: Can carry-over be used before User Story 2 merges, while a failed download still
  exits 0? → A: No. Carry-over waits for User Story 2; until then a resource that
  cannot be downloaded is skipped (FR-034).

From the eighth adversarial review of #44 (agent, on 78d81fe):

- Q: "Never two releases in a row" relied on `carried_over.txt`, which says nothing
  about a file put in place by hand, or carried over silently before this feature. How
  is that closed? → A: The download step records each file it really downloads in
  `downloaded.txt` (FR-036), kept across reruns within a release; a carried-over file
  must be named there by the previous release with the same SHA-256 (FR-035). The
  first carry-over after this feature, when the previous release has no record, is
  checked by hand from its build log and the release before it. (A list of fresh files
  was considered and not chosen: a rerun within a release makes a file it really
  downloaded look fresh.) *(Changed by the ninth review, below: no check by hand.)*

From the ninth adversarial review of #44 (agent, on fac1e59):

- Q: Nothing in the logs tells a download from a skipped or hand-placed file, so the
  check by hand for a release without `downloaded.txt` cannot be done. What then? → A:
  No carry-over from a release without `downloaded.txt`: the verifier fails. For the
  next release, ZincTarget and ZincSubstances are skipped unless ZINC gives automated
  access.

From the re-review of #44 at d33af7f (adamjohnwright, written with Claude):

- Q: A file carried over without a `carried_over.txt` line (copied from S3 and
  touched, restored from the wrong release, or left in the workspace) passed every
  check and showed as fresh. How is it caught? → A: The verifier fails every expected
  file that this release neither downloaded (a `downloaded.txt` line naming this
  release, with its SHA-256) nor declared carried over (FR-037). To make that
  possible, each `downloaded.txt` line names its release, which the download step
  reads from a new `releaseNumber` key in `config.properties` (FR-036; the user's
  choice over a command-line option).
- Q: The ninth review's notes, parked in tasks, contradicted the spec. → A: They are
  now requirements: the release in each record line (FR-036), the previous records
  needed only when this release carries a file over (FR-035), what the record proves
  and how it is written (FR-036), and the Jenkins details and merge order in T074 and
  the dependencies.

From the reviews of #54 (the constitution amendment) at 3c538a9 (adamjohnwright,
written with Claude):

- Q: "Once it passes the checks that resource's processing makes" means no check at
  all for the roughly 40 resources that accept an empty map today. Carry over before
  User Story 6? → A: No. Carry-over waits for User Story 6a: its check, a minimum of at
  least one link for every resource, and its pair counter, as well as User Story 2, FR-034 and FR-035; until
  then a resource that cannot be downloaded is skipped (FR-034).
- Q: Constitution 1.0.0 reads as ratified beside "draft / Ratified: not yet". → A: The
  amendment is 0.2.0; ratification is separate.

From the re-review of #44 at a1c462d (adamjohnwright, written with Claude):

- Q: A file that is "NOT ACCOUNTED FOR" without anyone putting it in place by hand (a
  half-written UniProt file, a build before FR-036, an earlier release's folder): how
  does the release go on? → A: Delete the file and run the download job again; never
  add a `downloaded.txt` line by hand. FR-037's check merges only once the current
  release's files were all downloaded by builds that write the record (FR-037).
- Q: A malformed `downloaded.txt` line, such as one cut short by a killed JVM? → A: It is
  ignored with a warning, so its file loses its record; each line is written in a
  single write ending with its newline, after a newline if the file lacks one (record
  files, under FR-036).

## User Scenarios & Testing *(mandatory)*

The users are the release team who run the pipeline (by hand or from Jenkins) before
each Reactome release, and the readers who follow the links it inserts.

### User Story 1 - A failed download never replaces the last good file (Priority: P1)

A release manager runs the downloads. One resource's server answers with an error
page (a 404, a 500, or a login page behind a redirect) or the connection drops partway
through a response sent in chunks. Today that page or partial body can
be saved as the resource's file, then processed and inserted as if it were real data.
After this change the download is refused, the previous good file is left as it was,
and the resource counts as failed.

**Why this priority**: it is the path by which wrong or missing links reach readers
without anyone noticing, and it affects every resource that uses the shared download.

**Independent Test**: against a local test server, answer a download with each of: a
non-success status, a redirect, and a chunked body cut short; check the
resource's existing file is unchanged and the download reports a failure.

**Acceptance Scenarios**:

1. **Given** a resource with a good file already downloaded, **When** its server
   answers with a client or server error status (4xx or 5xx), **Then** the download
   fails, the existing file is unchanged, and no partial file is left behind.
2. **Given** the same, **When** its server answers with a redirect that the download
   does not follow, **Then** the download fails naming the status (and where it was
   sent, without credentials or signed query strings), and the existing file is
   unchanged.
3. **Given** the same, **When** the server sends the response in chunks and the
   connection ends before the last chunk, **Then** the download fails and the existing
   file is unchanged.
4. **Given** a resource with no previous file, **When** any of the above happens,
   **Then** no file is created for it.
5. **Given** the same, **When** the server answers 200 with an HTML page (for example a
   login page reached through a redirect the client followed), **Then** the download
   fails and the existing file is unchanged, unless that resource's file is expected to
   be HTML.
6. **Given** a normal successful response, **When** the resource is downloaded,
   **Then** it is saved exactly as before this change.

---

### User Story 2 - A failed refresh is reported and fails the run (Priority: P1)

A release manager (or Jenkins) runs the downloads. One resource still fails after all
its retries. Today the run logs a line and exits with success. In Jenkins the download
verifier then fails the job if that resource's file is missing, which is the usual case,
as each build starts with an empty `downloads` folder (research R20). But a file kept
from an earlier failed build, or one skipped as fresh, passes the verifier (which
today never compares sizes, and after User Story 7 stops only a file more than 10%
smaller), and a run by hand has no verifier at all: the insertion step then uses the
old file. In every case the reason is only in the log. After this change the
run ends with a summary naming every resource that could not be refreshed and exits
with a failure status.

**Why this priority**: without it, User Story 1 only moves the problem: a refused
download is still invisible unless someone reads the whole log, and the verifier
catches it only when the file is missing. Every other story reports its failures
through the summary it adds.

**Independent Test**: run the download step for two resources where one always fails;
check the other is downloaded, the summary names the failed one, and the exit status is
not zero.

**Acceptance Scenarios**:

1. **Given** several resources, **When** one fails on every attempt, **Then** the
   others are still downloaded, the run ends with a message naming the failed resource
   and the reason for its last failure, and the exit status is not zero.
2. **Given** several resources, **When** one fails at first but succeeds on a retry,
   **Then** the run succeeds (exit status zero) and the log notes the retry and the
   wait before it.
3. **Given** downloads and insertions in the same run, **When** a resource's download
   fails on every attempt, **Then** that resource is not inserted from its old file;
   the other resources are still inserted, and the run still exits with a failure
   status.
4. **Given** many resources downloading at once, **When** several fail at the same
   moment, **Then** every one of them is retried and reported (none is lost).
5. **Given** an insertion that fails, **When** the run ends, **Then** the other
   resources have still been inserted, the failed one is named in the summary, and the
   exit status is not zero.

---

### User Story 3 - An unknown resource name is refused up front (Priority: P2)

A release manager types a resource name with a typo, such as `-r COMSIC`. Today the run
starts anyway and hits a `ClassNotFoundException` about a class name built from the
typo: with `-d` alone it is caught for that resource, tried 4 times, logged, and the run
still exits 0; with insertion as well it stops the run. After this change the run stops before doing anything, says which names are unknown, and
lists the valid ones.

**Why this priority**: it wastes time and confuses, but it cannot make a wrong link.

**Independent Test**: run with `-r COMSIC` and with `-r COSMIC,Nope`; check nothing is
downloaded or inserted, the message names the unknown names and lists the valid ones,
and the exit status is not zero.

**Acceptance Scenarios**:

1. **Given** `-r` with one unknown name, **When** the run starts, **Then** it stops
   before any download or insertion, names the unknown name, lists the supported names
   (as `-l` does), and exits with a failure status.
2. **Given** `-r` with a mix of known and unknown names, **When** the run starts,
   **Then** it stops in the same way and runs none of them.
3. **Given** `-r` with a known name in a different case (`cosmic`), **When** the run
   starts, **Then** it is refused like any unknown name, and the message suggests the
   correctly cased name.
4. **Given** `-r` with only known names, **When** the run starts, **Then** it runs as
   before.

---

### User Story 4 - COSMIC links match on the primary gene name only (Priority: P3)

A reader follows a COSMIC link from a human protein in Reactome. Today a protein can be
linked through any of its gene name synonyms, so TADA2A is linked to COSMIC's ADA2
page, which is a different gene. After this change a protein is linked to COSMIC only
when its primary gene name (the first one listed for it) is a COSMIC gene symbol, and
the link uses that name.

**Why this priority**: it fixes real wrong links. It had to wait for PR #20, which
rewrote the COSMIC processing; #20 merged on 2026-12-23, so it can now be done.

**Independent Test**: process a small COSMIC genes file against proteins whose primary
names and synonyms are known; check that only primary-name matches are linked.

**Acceptance Scenarios**:

1. **Given** a protein whose primary gene name is a COSMIC symbol, **When** COSMIC is
   processed, **Then** it is linked to that symbol only, even if a synonym is also a
   COSMIC symbol.
2. **Given** a protein whose primary gene name is not a COSMIC symbol but a synonym
   is, **When** COSMIC is processed, **Then** it is not linked.
3. **Given** a protein with no gene names, **When** COSMIC is processed, **Then** it is
   not linked.
4. **Given** a UniProt accession shared by several human proteins in Reactome with
   different primary names, **When** COSMIC is processed, **Then** each primary name
   that is a COSMIC symbol is linked, and no synonym is.
5. **Given** a COSMIC file in which no primary gene name matches, **When** COSMIC is
   processed, **Then** it fails as it does today for a file that maps nothing.

---

### User Story 5 - Every download is written in full or not at all (Priority: P1)

*Added 2026-12-24 from issue #26.*

A release manager runs the downloads and one is interrupted partway: the connection
drops, the server stops answering, or the process is stopped. The shared download and
most resource-specific ones already write to a temporary file and move it into place
only when complete. The UniProt mapping downloads do not: they write the file a batch
at a time, so an interruption leaves a short file that looks complete. Because that
file counts as fresh (the code downloads again only a file that is missing, empty, or
at least 3 whole days old), the next run skips the download and uses it. After this
change every download either replaces the file whole or leaves the previous one.

**Why this priority**: a short file is processed and inserted without any error, so
links go missing for a whole release and nobody is told (constitution I).

**Independent Test**: make each download that writes its own file fail after part of
its content is written; check the previous file is unchanged, no partial file is where
processing reads, and a rerun downloads again instead of skipping.

**Acceptance Scenarios**:

1. **Given** a resource with a good file already downloaded, **When** its download
   fails after writing part of the new content, **Then** the previous file is
   unchanged and the download counts as failed.
2. **Given** a resource with no previous file, **When** its download fails partway,
   **Then** no file is created for it.
3. **Given** a download failed partway, **When** the run is started again within 2
   days, **Then** the resource is downloaded again rather than skipped as fresh.
4. **Given** a download that succeeds, **When** it is saved, **Then** the file has the
   same content and permissions as before this change.

---

### User Story 6 - A file that maps nothing, or far too little, is refused (Priority: P2)

*Added 2026-12-24 from issue #26.*

A resource changes its file format, or its server returns an empty answer or an error
page with a success status (see #17 and #22). The file downloads without error, its
processor finds nothing it recognises, and the resource is inserted with zero links;
the run succeeds. This cost two releases of HGNC links (#24). HGNC, VGNC, COSMIC,
Orphanet, ENZYME, ExplorEnz and six of the nine ZINC resources already refuse a file
that maps nothing; about 40 other resources do not. After this
change every resource refuses a file that maps nothing, and one that maps far fewer
links than expected, and the run reports it as failed.

**Why this priority**: it catches what User Stories 1 and 5 cannot: a file that
arrived whole and with a success status, but is not the data.

**Independent Test**: on the path every resource's insertion takes, give a processed
file that maps no pairs, and one that maps fewer than the resource's minimum; check each
is refused with a message naming the resource and the file, and nothing is inserted for
it. Check that every resource has a minimum.

**Acceptance Scenarios**:

1. **Given** any resource, **When** its file is empty, has only a header, or is an HTML
   page, so that it maps no pairs or fewer than the resource's minimum, **Then**
   processing fails naming the resource and the file, and none of its links is inserted.
2. **Given** any resource, **When** its file maps fewer links than that resource's
   minimum, **Then** processing fails, giving the count and the minimum.
3. **Given** a resource refused this way, **When** the run ends, **Then** it is named in
   the run's failure summary and the exit status is not zero (as in User Story 2).
4. **Given** a resource whose file maps at least its minimum, **When** it is processed,
   **Then** it is inserted as before this change.

---

### User Story 7 - The download verifier refuses a missing file or one that shrank by more than 10% (Priority: P1)

*Added 2026-12-28 from a review of #44.*

After every Jenkins download run, the download verifier (`graph-add-links-verifier`)
checks the downloads against the previous release's listing of files and sizes. It
fails the job when a resource's file is missing, and is meant to fail it when a file is
smaller than last release's. That size check never fires: it looks a file up by its
bare name (`hgnc.txt`), while the listing names it `downloads/hgnc.txt`, so every file
counts as new and passes (research R20). Were it to fire, it would fail a file one byte
smaller, which a release can legitimately be. After this change the verifier fails
when a file is missing or empty, or more than 10% smaller than the same file in the
previous release; a file that genuinely shrank can be allowed a larger decrease, by
name, for one run.

**Why this priority**: it is the check that stops a Jenkins release before anything is
inserted, and today its size half does nothing: a file cut to a fraction of its size
passes as long as it exists.

**Independent Test**: with a previous listing in the download job's format and a
download directory, check that a missing file and a file 11% smaller fail, each named
with both sizes; that files 10% smaller, larger, or new since the last release pass;
and that a file allowed a larger decrease by name passes while the others keep 10%.

**Acceptance Scenarios**:

1. **Given** last release's listing, **When** a resource's file is missing, **Then** the
   verifier fails, naming the file (as today).
2. **Given** the same, **When** a file is more than 10% smaller than its listed size,
   **Then** the verifier fails, naming the file, both sizes and the decrease.
3. **Given** the same, **When** a file is at most 10% smaller, or larger, **Then** it
   passes.
4. **Given** a file the previous listing does not name (a new resource or file),
   **When** it is present, **Then** it passes; its size has nothing to compare with.
5. **Given** `hgnc.txt` allowed a 25% decrease for the run, **When** it is 20%
   smaller, **Then** it passes, and if 30% smaller it fails; another file 20% smaller
   still fails.
6. **Given** a file in a subfolder of the download directory (`biomart/…`), **When** it
   is checked, **Then** it is compared with its own line in the listing, not with
   another file of the same name.
7. **Given** a previous listing that cannot be read, has a line that is not a size
   and a path under `downloads/` or `./`, or names none of the expected files, **When**
   the verifier runs, **Then** it fails saying so, rather than comparing against
   nothing.
8. **Given** no previous listing named on the command line, **When** the verifier
   runs, **Then** it refuses to start, rather than using a file it happens to find.
9. **Given** a `carried_over.txt` naming a file from two releases back, or one whose
   size differs from the previous listing's, or one the previous release also carried
   over, or one the previous listing does not name, or one the previous release's
   `downloaded.txt` does not name with the same SHA-256, **When** the verifier runs,
   **Then** it fails naming the file and the reason (FR-035).

### Edge Cases

- A redirect that the download already follows on purpose (BioMart's, for example)
  keeps working; only a redirect left unfollowed is a failure.
- A success status other than 200 (such as 204 No Content) is a failure for a file
  download, because it carries no file.
- A response that announces its length and is cut short already fails today; that stays.
- A response with no announced length and no chunks, cut short by the connection
  closing, looks complete and is saved. The minimum pair count (User Story 6) catches it
  only when the file lost more than about half its pairs, and not at all while a
  resource's minimum is still 1 (before User Story 6's measured minimums); a smaller
  loss is a known limit.
- An error status from a server whose body is a valid-looking file (a cached copy, say)
  still fails: the status decides, not the body.
- A resource that downloads several files fails as a whole if any of its files fails,
  and none of its files is replaced by an error page.
- A resource that was fresh enough to skip (its file under 3 whole days old) is not a
  failure.
- A resource whose file is legitimately HTML is marked as such in its download entry,
  and is not refused for it (FR-025).
- Guide to Pharmacology (GTPLigands, GTPTargets and PharmacoDB's GtoPdb file) deletes
  its old file before downloading, so a failed download leaves no file rather than the
  previous one; ZINC deletes an old file it finds invalid. Both are listed exceptions to
  FR-001 and FR-004 (research R3).
- A server that accepts the connection but never answers fails the download after its
  timeout (FR-026), instead of holding up the whole run.
- FlyBase's listing page, fetched to find the current file name, is HTML by design: it
  gets the status check and timeouts, never the HTML refusal (FR-025 is about the file).
- A UniProt mapping answer of 200 whose body is an error, an HTML page or empty is a
  failed batch, not "no mappings" (FR-030); accessions UniProt reports it could not map
  are normal and only logged.
- A resource that keeps failing is retried after waits of 1, 5 and 15 minutes, so a run
  with a failing resource takes about 21 minutes longer, plus three more attempts of
  the slowest failing resource (for a UniProt-mapped resource, its whole download)
  (FR-029).
- A UniProt batch that fails is tried again up to 3 times inside the download before
  the attempt fails (FR-030).
- The ZINC15 resources (#38) fail every download, so their files are missing and the
  verifier already fails the download job. Until #38 is fixed, the 6 that also check
  ZINC15 listings at insertion are removed; for the other 2 the release uses ZINC's
  automated access if it comes, or else carries their files over under the same rules
  as any resource, which is possible only if the previous release downloaded them, or
  skips them (Assumptions, "ZINC15").
- A resource whose server stays down through the release window: the release manager
  carries its file over from the previous release, if the rules allow, or skips it
  (Assumptions, "A download that keeps failing").
- A file that shrinks by more than 10% between releases fails the verifier even if it
  is right. Running the download again does nothing, as the file is now fresh. The
  release team looks into it, then either deletes the file and runs the download job
  again, or runs the job again allowing that file, by name, a larger decrease, which
  the release notes record (User Story 7).
- A file put in place by hand, under 3 whole days old, is not downloaded and counts as
  fresh; the run summary lists every download skipped as fresh. In the Jenkins download
  job the verifier then fails it, as nothing in this release's `downloaded.txt` or
  `carried_over.txt` accounts for it (FR-037). A run by hand has no verifier, so there
  the summary is the only sign.
- If the resource the insertion job refuses is the last in its order, there is nothing
  to resume from; the job is finished by hand (contracts/cli.md, recovery).
- A file whose pairs pass the minimum but whose source identifiers match nothing in
  the graph (a column moved, say) inserts zero links without failing. This is a known
  limit, left to spec 002 (#50).
- `-r HGNC,HGNC` is refused, because inserting a resource twice duplicates its links
  (FR-027).
- For a resource with several files (one per species, or two sources), the minimum is
  on the total: one species or file mapping nothing can pass while the total stays at
  or above the minimum. This is a known limit (a follow-up issue).
- An insertion that fails part way may leave part of the resource's data in the graph;
  the release recovers by restoring the backup the insertion job takes before each
  resource, not by inserting again.
- When downloads are run without insertions, the run's failure status alone tells
  Jenkins the step failed.
- An empty `-r` value, or one with spaces around a name, is refused with the same message.
- Error messages name the resource and the HTTP status, never credentials, API keys or
  signed URLs (constitution IV).
- A download that writes its file in several steps (a header, then one batch of answers
  at a time) is treated like any other: a failure at any step leaves the previous file.
- A download that is stopped outright (the process is killed) leaves at most a temporary
  file that the processing step never reads, and that the next run does not mistake for
  a fresh download.
- A file with a header line and no data maps nothing, and is refused like an empty file.
- A file in which only blank or malformed lines remain maps nothing, and is refused.
- A resource that genuinely has very few links still works: its minimum is about half
  its own count, however small. No resource is left without a minimum except as listed,
  with its reason, in the plan.
- Until each resource's measured minimum is set (the second User Story 6 pull request),
  every minimum is 1: a file that maps nothing is refused, but an error page that a
  processor happens to read as a few pairs is not. The minimums are set before the
  next release run.
- A resource that genuinely shrinks below its minimum fails the run until its minimum
  is lowered by hand; comparing with the previous release's link count is not done
  (the verifier compares file sizes, not link counts: User Story 7).
- Removing synonym matching drops some COSMIC links that were right (a protein whose
  primary name differs from COSMIC's symbol for the same gene); the count of links lost
  is measured and reported in the pull request.

## Requirements *(mandatory)*

### Functional Requirements

**Downloads (User Story 1)**

- **FR-001**: A file download MUST fail, and leave any existing file for the resource
  unchanged, when the server's final answer has a status other than success with a body
  (200, or 206 where a partial download was asked for).
- **FR-002**: A file download MUST fail when the server answers with a redirect that is
  not followed, naming the status and the target host only.
- **FR-003**: A file download MUST fail when the connection ends before the response is
  complete, whether the server announced its length or sent the body in chunks. A body
  with neither, ended only by the server closing the connection, cannot be told apart
  from a complete one; User Story 6's minimum pair count catches only a large loss
  (Edge Cases).
- **FR-004**: A failed download MUST leave no partial or temporary file where the
  processing step would read it.
- **FR-005**: These checks MUST apply to every resource that uses the shared download,
  and to resource-specific downloads that read an HTTP response into a file, unless a
  resource is listed as an exception with its reason in research R3.

**Failed refreshes (User Story 2)**

- **FR-006**: After all retries, the run MUST log one summary naming each resource that
  could not be downloaded and the reason for its last failure, and listing each
  resource whose download was skipped because its file was fresh.
- **FR-007**: The run MUST exit with a non-zero status when any resource could not be
  downloaded or inserted.
- **FR-008**: When downloads and insertions run together, a resource whose download
  failed MUST NOT be inserted; the other resources MUST still be processed.
- **FR-024**: A failure processing or inserting one resource MUST NOT stop the
  processing or insertion of the other resources; it is recorded and counts as failed
  (FR-006, FR-007).
- **FR-009**: Recording which resources failed MUST be safe while resources download in
  parallel: no failure may be lost or recorded wrongly.
- **FR-010**: The number of attempts per resource MUST stay as it is today, 4 (once,
  then 3 retries), and each retry MUST be logged as "attempt n of 4".
- **FR-029**: Before each retry, the run MUST wait, longer each time: 1 minute before
  the second attempt, 5 before the third, 15 before the fourth. Only resources that
  failed wait; each wait is logged with the resources it is for.

**Resource names (User Story 3)**

- **FR-011**: Before any download or insertion, the run MUST check every `-r` name
  against the supported resource names.
- **FR-012**: If any name is unknown, the run MUST stop, name each unknown name, list the
  supported names, suggest a supported name that differs only in case if there is one,
  and exit with a non-zero status.

**COSMIC matching (User Story 4)**

- **FR-013**: A human protein MUST be linked to COSMIC only when its primary gene name
  is a COSMIC gene symbol, and the link MUST use that name.
- **FR-014**: Gene name synonyms MUST NOT be used to make COSMIC links.
- **FR-015**: COSMIC processing MUST still fail when no protein maps, as it does after
  PR #20.
- **FR-016**: The pull request for this story MUST report, from a Reactome graph
  database, how many COSMIC links the change removes and adds, with a sample of each.

**Whole-file downloads (User Story 5)**

- **FR-018**: Every download MUST write its file so that the processing step sees
  either the previous file or the complete new one, never a partly written file. This
  includes downloads that build their file in several steps, such as the UniProt
  mapping downloads.
- **FR-019**: A failed download MUST NOT leave a file that the next run takes as a
  fresh download and skips.
- **FR-020**: A completed download MUST have the same permissions as a file written
  directly would have.

**Files that map nothing or too little (User Story 6)**

- **FR-021**: Every resource's processing MUST fail when its file maps no source
  identifier to a resource identifier, naming the resource and the file.
- **FR-022**: Every resource's processing MUST fail when its file maps fewer
  source-to-resource identifier pairs than a fixed minimum for that resource, giving
  the count found and the minimum. Each minimum is set at about half of the resource's
  count when this feature is built, is kept with the resource, and is changed by hand
  (in a reviewed pull request) when a resource genuinely shrinks. The check needs no
  network or graph database access, so it is unit-tested like any processor.
- **FR-023**: A resource refused under FR-021 or FR-022 MUST count as failed for the
  run's summary and exit status (FR-006, FR-007), and none of its links may be
  inserted; the other resources MUST still be processed.

**Download verifier (User Story 7)**

- **FR-031**: The download verifier MUST fail when a file named by a `localName` in
  the resource list is missing from the download directory, or empty, naming each.
- **FR-032**: The download verifier MUST fail when a file is more than 10% smaller than
  the same file in the previous release's listing, naming the file, both sizes and the
  decrease: it fails when `size × 100 < listed × (100 − p)`, in whole numbers, with
  `p` = 10, so a file exactly 10% smaller passes. A file can be allowed a larger whole
  percentage `p`, from 0 to 99, by its path, for one run (a `p` below 10 makes its
  check stricter); the Jenkins download job takes these as a job parameter, and the
  release notes record each. A file is matched to the listing line that names its path
  under the download directory (`downloads/<path>`, as the download job writes it, or
  `./<path>`). A file the listing does not name, or lists at 0 bytes, has no size to
  compare with. `carried_over.txt` itself is not size-checked.
- **FR-033**: The download verifier MUST read the previous release's listing only from
  a file named on its command line, and MUST refuse to start without one. It MUST fail,
  saying why, when that listing cannot be read, repeats a path, has a line that is not
  a size and a path under `downloads/` or `./`, or names none of the expected files, or
  when a file's size cannot be read; and MUST refuse, before checking anything, an
  allowance that is not a whole number from 0 to 99, names no path or a path that is
  not an expected file, or repeats a path.
- **FR-035**: When the download directory has a `carried_over.txt`, the download
  verifier MUST fail, naming the file and the reason, when a line in it is not a path,
  a release and a SHA-256; names a path that is not an expected file; names a release
  other than the one before `-r`; names a file the previous listing does not name, or
  lists at 0 bytes, or whose size is not exactly its size in the previous listing, or
  whose SHA-256 differs from the line; names a file that the previous release's
  `carried_over.txt` also names (never two releases in a row); or names a file whose
  last line in the previous release's `downloaded.txt` (FR-036) does not name that
  release and the same SHA-256, including when the previous release has no
  `downloaded.txt` (it ran before FR-036): a file can be carried over only from a
  release that recorded downloading those bytes. When this release has a
  `carried_over.txt` and the previous listing names `carried_over.txt` or
  `downloaded.txt` (as `downloads/<name>` or `./<name>`), the verifier MUST be given
  that file and MUST fail without it; with no carry-over it needs neither, so a lost
  copy in S3 does not stop later releases.
- **FR-037**: The download verifier MUST fail, naming each, every expected file that is
  present but neither downloaded in this release (its last line in this release's
  `downloaded.txt` names release `-r` and the file's SHA-256) nor named in this
  release's `carried_over.txt`: so a file put in place by hand, restored from another
  release, or left in the workspace by an earlier release, is never passed as fresh.
  A rerun within the release keeps the earlier build's lines, so a file downloaded by
  an earlier build of the same release passes. Ordinary runs can also leave such a
  file: a UniProt-mapped file half-written by an aborted build (until User Story 5),
  files from builds before FR-036 merged, or a folder from an earlier release's failed
  build. The recovery is to delete each such file (or the whole leftover folder) and
  run the download job again, which downloads and records them (contracts/cli.md); a
  `downloaded.txt` line is never added by hand. FR-037's check (T083) merges only once
  every file in the current release's `downloads` folder was downloaded by a build that
  included FR-036 (T082), as the release manager confirms (between releases, for
  example), since files from earlier builds have no line.
- **FR-036**: The download step MUST append to `downloaded.txt` at the top of the
  download directory a line for each file it downloads (its path, the release, its
  SHA-256 and the time, in UTC), keeping earlier lines, so the record survives reruns
  of the download job within a release; never for a file skipped as fresh, carried
  over, or whose download failed. The release comes from a new `releaseNumber` key in
  `config.properties`, which a download run requires (a whole number, or the run
  exits 2 before downloading anything); the Jenkins download job fails before running
  the jar when it is not the release being built. The SHA-256 is computed and the
  line appended while the file's own lock is held, and appends from parallel
  retrievers are serialized, as several resources share a file. The record proves
  where a file came from and when, not that its content is good, which User Stories 1,
  5 and 6 check. The last line for a path is the one that counts.
- **Record files** (`carried_over.txt`, `downloaded.txt`): one line per file, fields
  separated by a tab, the path as under the download directory with no `downloads/` or
  `./`, the SHA-256 as 64 lowercase hexadecimal digits. In `carried_over.txt` a repeated
  path or a malformed line is an error. In `downloaded.txt` a malformed line, such as
  one cut short when the JVM was killed, is ignored with a warning naming its line
  number, so its file loses its record (and fails FR-037, or cannot be carried over
  from that release); the download step writes each line in a single write that ends
  with its newline, and first writes a newline if the file does not end with one, so a
  line cut short never joins the next. Neither file is size-checked. The verifier and
  the download step read them through one parser.

**Carried-over files (Assumptions, "A download that keeps failing")**

- **FR-034**: The download step MUST NOT download a file named in `carried_over.txt` at
  the top of the download directory, whatever its age, and MUST fail its resource when
  such a file is missing or its SHA-256 is not the one recorded there. The run summary
  MUST list each carried-over file, with the release it came from, under its own
  heading, never as fresh. Carry-over is available only once User Story 2, User Story 6a (T050 to T059: the check, a minimum of 1 for every resource, and the pair counter), FR-034 (T078) and FR-035 (T081) have merged,
  so that such a failure fails the download job, the record is checked and the file maps at least one link; until then
  a resource that cannot be downloaded is skipped.

**Found by the reviews of #44**

- **FR-025**: The shared download MUST refuse an answer whose content type is HTML,
  leaving any existing file unchanged, unless the resource's download entry says HTML is
  expected.
- **FR-026**: Every download MUST give up when it cannot connect within a stated
  timeout or receives nothing for longer than a stated read timeout, including the
  UniProt mapping requests, the FlyBase file listing and the Pharos requests, and count
  as a failed attempt. Each UniProt request also has an overall time limit, and the
  wait for a UniProt job is measured by the clock; the other downloads have no overall
  limit, so a server that keeps sending a little at a time is not cut off.
- **FR-027**: The run MUST refuse a `-r` list that names a resource more than once.
- **FR-028**: An insertion MUST count as succeeded only after every write it sent to the
  graph database has completed without error; a failed write fails that resource.
- **FR-030**: The UniProt mapping MUST fail a batch whose results answer does not parse
  as UniProt's results (an error message, an HTML page or an empty body), and with it
  the whole download; accessions listed as not mapped (`failedIds`) MUST be logged with
  their count and are not a failure. A failed batch (any of the failures above, a
  curl failure, a failed job, or a job not finished within 5 minutes) MUST be tried
  again up to 3 times, after 10, 30 and 90 seconds, before the download fails.

**All stories**

- **FR-017**: No error message or log line added by this feature may contain
  credentials, API keys or signed URLs.

### Key Entities

- **Resource**: a named external database Reactome links to (COSMIC, HGNC, ...), with a
  downloaded file, a processor, an entry in the resource list, and a fixed minimum
  number of identifier pairs its file must map (FR-022).
- **Download result**: for each resource in a run, succeeded, skipped as fresh, or
  failed with a reason after a number of attempts.
- **Gene names of a protein**: an ordered list; the first is its primary (official)
  name and the rest are synonyms.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: In tests, none of the four failure kinds in User Story 1 (error status,
  unfollowed redirect, HTML answer, response cut short) ever changes a resource's
  existing file.
- **SC-002**: A run in which any resource fails to download or insert ends with a
  failure status 100% of the time, and its final summary names every failed resource.
- **SC-003**: In a test with many resources failing at once, every failure is recorded
  in all of at least 100 repeated runs.
- **SC-004**: A run with an unknown `-r` name stops within the time it takes to read the
  resource list, before any network or database access.
- **SC-005**: After the COSMIC change, none of the links checked from a sample of the
  links that changed is made through a synonym (TADA2A/ADA2 included), and the
  number of links removed is known and stated.
- **SC-006**: Every new test is seen to fail without its change, as CLAUDE.md requires.
- **SC-007**: In tests, a download interrupted at any point never changes a resource's
  existing file, for every download that writes its own file.
- **SC-008**: In tests, a processed file that maps no pairs, or fewer than the minimum,
  is refused on the one path every resource's insertion takes, and leads to no
  insertion; and every resource in the resource list has a valid minimum.
- **SC-009**: On the next release run, no resource is inserted from a file that maps no
  pairs or fewer than its minimum. (A file whose pairs match nothing in the graph can
  still insert zero links: a known limit, Edge Cases; T069 compares link counts after
  the release to catch it.)
- **SC-010**: In tests with a listing in the download job's format, the verifier fails
  on every missing file and every file more than 10% smaller than listed, and passes a
  file 10% smaller, larger or new; it fails on every malformed or misnamed listing line
  and every `carried_over.txt` line that breaks FR-035, and on every file neither
  downloaded this release nor declared carried over (FR-037); each new test is seen to
  fail on today's verifier.

## Assumptions

- **Delivery**: User Stories 1–3 can ship as separate pull requests off main. User Story
  4 waited for PR #20, which merged on 2026-12-23 (c69ef30); it now works off main
  like the others. User Stories 5 and 6 (added from
  issue #26) are independent of the others; User Story 6 can be split across several
  pull requests by groups of resources.
- **Issue #26**: User Stories 2, 5 and 6 together close it. Its suggestion "never
  insert a file the run couldn't refresh unless a flag says so" is met by FR-008 within
  a run that downloads and inserts. Running insertions alone (`-i`, optionally with
  `-r`) is the deliberate way to insert an existing file, so no new flag is added.
- **Primary name**: the first gene name listed on a Reactome ReferenceGeneProduct is
  its official symbol. The plan checks this against the v98 graph database.
- **Decision on synonyms** (user's choice, 2026-12-22): primary name only, accepting that
  some correct synonym-only links will go. Linking through a synonym when it is
  unambiguous was considered and not chosen.
- **Stale file and insertions**: when a download fails, inserting the resource from its
  older file is treated as "silently carried over" (constitution I) and is not done.
  The one exception is an explicit carry-over, under constitution 0.2.0 ("A download
  that keeps failing", below). Running insertions alone (`-i` without `-d`) still uses
  whatever file is there, as today.
- **Error pages served with success**: an HTML page served with status 200 is refused
  by the shared download (FR-025). An error answer in another format (plain text, an
  empty CSV) is caught only if it maps nothing or fewer links than the resource's
  minimum (User Story 6). Checking each resource's content in full (its columns and
  format, as HGNC's column check does) is per resource and stays out of scope here.
- **Release pipeline** (decided 2026-12-25): production runs downloads
  (`Jenkinsfile-Downloads`, `--downloads`) and insertions (`Jenkinsfile-Insertion`, one
  `--insertions --resources X` run per resource, with a graph backup before each) as
  separate jobs. After `--downloads`, the download job runs the download verifier
  (decided 2026-12-28; User Story 7, research R20), which fails it on a missing file,
  and so on most failed downloads already, as each build starts with an empty
  `downloads` folder. A failed download also makes the download run exit 1, so the
  download job fails before archiving, and the insertion job refuses to start until
  the downloads are fixed and run again. In the insertion job, a refused or failed resource fails its
  step and stops the job; the release team restores its backup and then resumes from
  it, or skips it (contracts/cli.md, recovery). FR-008, FR-023 and FR-024 apply within
  a single run, such as a manual `-d -i` run. One Jenkinsfile change, in its own pull
  request (decided 2026-12-27): `Jenkinsfile-Insertion` copies the files the download
  job uploaded to S3, file by file, into a `downloads` folder in its workspace (the
  `downloadDirectory` in its `Config` file) afresh on every run, a resumed one
  included, keeps only the files the download job's last run listed in
  `files_and_sizes.txt`, fails before any graph backup if a listed file is missing or
  has another size, and deletes the folder in its archive stage. It
  replaced unpacking `addlinks-downloads-v<release>.tar.gz` into
  `/tmp/add-links-downloads`, a holdover that nothing creates.
- **ZINC15** (decided 2026-12-26, after the third and fourth reviews of #44; changed
  2026-12-28): the 8 ZINC15 resources (#38) fail every download behind its CAPTCHA,
  so their files are missing and the verifier already fails the download job (research
  R20). Until #38 is fixed:
  - the 6 that also check each ZINC15 listing at insertion (ZincBiogenic,
    ZincFDAApproved, ZincInvestigational, ZincMetabolites, ZincPredictionsPurchasable,
    ZincWorldDrugs) are removed from `identifier-resources.json` in a small pull
    request that merges before the next release; their classes stay, so restoring them
    is reverting that change;
  - ZincTarget and ZincSubstances stay. The release team has asked ZINC for a way to
    download their files (`zinc_uniprot_ortholog.txt`, `zinc_uniprot_ortholog.csv`)
    without the CAPTCHA, such as an API key or an FTP server. If there is none by the
    next release, the release skips the two resources, removing them from
    `identifier-resources.json` in a reviewed pull request for that release (T022):
    the previous release ran before FR-036, so it has no record that it downloaded
    them, and they cannot be carried over (decided after the ninth review). A later
    release can carry over files that a release with FR-036 recorded, under the rules
    in "A download that keeps failing" (below);
  - the two resources' minimums are set from the files the release uses (User Story
    6).
- **A download that keeps failing** (decided 2026-12-28, from finding H2 of a review of
  #44; made explicit after the sixth review): when a resource's download fails in the
  Jenkins download job, the release manager reads the reason in the log (in the run's
  summary once User Story 2 has merged) and:
  - if its URL moved or its format changed, fixes `identifier-resources.json` or the
    code in a reviewed pull request and runs the download job again (it builds from the
    repository; the failed build's `downloads` folder is still there, so files under 3
    whole days old are not fetched again; after a longer wait every file is);
  - if its server is down, runs the download job again later;
  - if it is still down when the release cannot wait, and User Story 2, User Story 6a (T050 to T059: the check, a minimum of 1 for every resource, and the pair counter), FR-034 (T078) and FR-035 (T081) have merged
    (before User Story 2, today's run logs a failed download and exits 0, so a mismatched
    carried-over file would pass unseen; before User Story 6a, about 40 resources accept a
    file that maps nothing), carries the file over from the previous
    release, if all of these hold (constitution I, as amended in 0.2.0):
    - the previous release's `files_and_sizes.txt` names the file with the size of the
      copy in its S3 folder, so it is the file that release used, not a leftover;
    - the previous release did not carry it over itself (its `carried_over.txt`, if
      any, does not name it): never two releases in a row;
    - the previous release downloaded it itself: its `downloaded.txt` (FR-036) names
      it with the same SHA-256. A release from before FR-036 has no such record, and
      nothing in its logs tells a download from a file put in place by hand, so no
      file is carried over from it (decided after the ninth review);
    - the previous release inserted it: its release notes do not record the resource
      as skipped or refused at insertion. The verifier cannot see this (a file
      downloaded and then refused passes FR-035), and such a file is refused again at
      insertion, so this is not silent, but the release manager checks it first rather
      than carry over a file already known to be bad;
    - it passes the resource's checks: with the carried-over file in place, the resource
      maps at least its minimum, counted with `IdentifierPairCounter` (User Story 6a sets 1
      for every resource, User Story 6b the measured minimums), and passes its own
      processing at insertion.

    The release manager copies it into the download job's `downloads` folder, adds a
    line for it to `downloads/carried_over.txt` (its path under `downloads`, the release
    it came from, its SHA-256), and runs the download job again. The download step does
    not fetch it, checks its SHA-256, and lists it as carried over (FR-034); the
    listing, and so S3, include `carried_over.txt`, which records the carry-over for
    the release. The verifier enforces the first two rules and the record (FR-035):
    the release named is the one before, the previous listing names the file with
    exactly its size, the SHA-256 matches, the previous release's `carried_over.txt`
    does not name the file, and its `downloaded.txt` names it with that SHA-256. Its size comparison proves nothing for such a file; the pair counter and the
    resource's processing are what check its content;
  - otherwise skips the resource for that release, removing it from
    `identifier-resources.json` in a reviewed pull request, and restores it only after
    that release's insertion job has succeeded, or been finished by hand, including
    any resume (both jobs build from the repository, so restoring it sooner would make
    the insertion job look for a file it does not have).

  The release manager decides, and records in the release notes the resource, the
  reason, the route taken and, for a carried-over file, the release it came from and
  its size and SHA-256, and opens an issue for each resource carried over or skipped.
  ZINC15 follows the same rules while it waits for automated access ("ZINC15",
  above).
- **ComplexPortal SARS** (#45): its resources fail at insertion and stop the
  insertion job, as they already do today; resuming after them works, as they are not
  last.
- **Retries**: the existing retry count and the freshness rule (a file under 3 whole
  days old is not downloaded again) are kept; a wait is added before each retry
  (FR-029).
- **Exit status**: Jenkins treats a non-zero exit as a failed build; nothing else reads
  the exit status.
