# Quickstart: validating "Close download and linking safety gaps"

How to check each user story works, from unit tests to a live run. Behaviour is
defined in [contracts/cli.md](./contracts/cli.md); terms in [data-model.md](./data-model.md).

## Prerequisites

- Java 11 and Maven, as CI uses (`.github/workflows/tests.yml`). On a newer JDK add
  `-DargLine=-Dnet.bytebuddy.experimental=true` to `mvn test`.
- For the live checks only: the release server, a scratch `config.properties` (a copy
  of the real one with its own download directory and, where `-i` is used, a scratch
  graph database; readable only by you, `chmod 600`, and deleted afterwards, as it
  holds credentials), and read access to the graph database the release is building.

## 1. Unit tests (every pull request)

```bash
mvn test
```

Expected: all tests pass, none touches the network or a graph database. For each story
the pull request names its new tests and shows each one failing on the code without the
change (SC-006). A test that only fails to compile without the change proves nothing,
so:

- **A test of existing code through a new seam**: add the seam in its own commit that
  changes no behaviour, run the test on that commit, and see the assertion fail.
- **A test of a new class**: break the class on purpose (a plain `HashMap` in
  `RunReport`, a check removed, a wait skipped), see the test fail, and restore it.
- **A test of a race** (many failures at once): run it against the broken version
  enough times to see it fail at least once, and say how many runs that took.

The pull request records which method each test used.

| Story | Tests that prove it |
|---|---|
| 1 | Shared download against a local server answering 404, 500, 204, an `http`→`https` 301, a 200 with `text/html` (refused, and accepted when the entry has `htmlExpected`), and a chunked body cut short: the existing file is unchanged, no `.part` file is left, and the message has no query string. A normal 200 is saved byte for byte; the request sends `Accept: */*`. FlyBase's listing: a 204 and an `http`→`https` 301 fail with a message naming the status (today their body is read as a listing, and fails, if at all, only because no file name is found), an HTML listing does not. Entries sharing a `localName` are configured alike, `htmlExpected` included (the existing `SharedLocalFileConfigurationTest`). A real two-file retriever (PharmacoDB) against a local server whose second file answers 204, with previous copies at least 3 days old so they are not skipped as fresh: the resource fails and that file's previous copy is unchanged. |
| 2 | Run logic with fake retrievers and zero waits: one always failing (4 attempts, exit 1, named in summary), one failing once (exit 0), waits asked for only for failed resources and in the order 1, 5, 15 minutes, many failing in parallel repeated 100 times (none lost), download failure skips insertion of that resource only, a failed write to the graph fails that resource and not the next. `Main.exitStatusFor` gives 3 for an unexpected exception and 2 for an option the command line does not accept. A download skipped as fresh is listed under "Not downloaded, file fresh". |
| 3 | `-r COMSIC`, `-r COSMIC,Nope`, `-r cosmic`, `-r ""`, `-r " HGNC"`, `-r HGNC,HGNC` ("Repeated resource name(s)"), `-r HGNC,HGNC,Nope` (both lines), `--nope` (usage text): exit 2, nothing run, message as in the contract; known names run. |
| 4 | COSMIC processor with fake ReferenceGeneProducts: primary-name match linked, synonym-only match not, no names not, two products on one accession each contribute their primary name, nothing matching refused. |
| 5 | Each UniProt retriever made to fail after part of its content: previous file unchanged, no file created when there was none, a stale `.part` from a killed run removed, curl failure or job `ERROR`, `FAILED` or `ABORTED` fails the download, job `NEW` keeps polling, a results answer that is an error, HTML or empty fails, `failedIds` are logged, every curl call carries its timeouts, a batch failing once then succeeding is retried and the download succeeds, a batch failing 4 times fails it, a job not finished within 5 minutes by the clock is a failed try. The FlyBase listing and both Pharos requests fail against a server that never answers (timeouts set to a second in the test). |
| 6 | Pair check with fake processors: 0 refused, below minimum refused with count and minimum, at minimum accepted, refused resource not inserted and others still are. Every resource in `identifier-resources.json` has a valid minimum. |
| 7 | Verifier through its new seams, with a listing written as the download job writes it (`<size> downloads/<path>`): a missing file, an empty file and a file 11% smaller fail, naming both sizes; files exactly 10% smaller, larger, new or listed at 0 bytes pass; `--allow_decrease hgnc.txt=25` (through the check seam) passes `hgnc.txt` 20% smaller and fails it 30% smaller, while another file 20% smaller still fails; a file in `biomart/` is compared with its own line; a `./<path>` line matches; an unreadable listing, a repeated path, a malformed line and an unreadable size fail; a line under another prefix and a listing naming no expected file fail; a `carried_over.txt` line naming the wrong release, a file the previous listing does not name or lists at another size, a wrong SHA-256, a file the previous `carried_over.txt` names or the previous `downloaded.txt` does not, each fail (FR-035); a path with a space is read whole; no `--previous_listing` exits 2 (a `files_and_sizes.txt` in the working directory is ignored), and so does an `--allow_decrease` of 100, -1, `ten`, or without a path or a value. On today's verifier the size cases pass, which shows the tests fail. |

## 2. Live measurements (once each, on the release server)

### Content types and statuses (before the User Story 1 change merges)

Run the US1 build (with `htmlExpected` set nowhere) for every resource into a scratch
download directory, with the scratch `config.properties`. It takes hours (the 12
UniProt-mapped resources map every accession) and reads the graph database for them:

```bash
java -jar graph-add-links-jar-with-dependencies.jar -c scratch-config.properties -d
```

The run's summary lists every download the new check refuses: an HTML answer, a
status other than 200, or a redirect the JDK does not follow (a 308, or between `http`
and `https`, which `curl -L` would have hidden). This covers the downloads with their
own handling (COSMIC, FlyBase, resources behind a login) through their real retrievers.
For each refusal, decide:

- the real file is served as HTML: set `"htmlExpected": true` on that entry, and on
  every entry sharing its `localName` (contracts/identifier-resources.md);
- the URL redirects or has moved: fix the URL in `identifier-resources.json`;
- the resource is really down or behind a CAPTCHA (ZincTarget and ZincSubstances, #38):
  note it; the release uses ZINC's automated access if it comes, or else carries the
  files over from the previous release or skips them (spec, Assumptions, "ZINC15").

To look at one URL by hand, send what the Java download sends. Java follows a
redirect only within the same protocol, and never a 308, so follow redirects and then
check that the scheme did not change and no 308 was followed:

```bash
curl -s -L -o /dev/null -A 'Mozilla/5.0' -H 'Accept: */*' \
  -w '%{http_code} %{content_type} %{num_redirects} %{url_effective}\n' "$URL"
curl -sIL -A 'Mozilla/5.0' -H 'Accept: */*' "$URL" | grep -iE '^(HTTP/|location:)'
```

The first command shows only where the chain ends; the second lists each hop, which is
how to see a 308, or an `http`→`https`→`http` change, in the middle of it. The survey
run itself is what decides; the hand check only explains a refusal.

Paste the refusals and what was done about each in the pull request. Without this, a
resource served as HTML or behind a new redirect would stop every release.

### Minimums (User Story 6)

Measure on a download run, into a scratch directory, of a build that includes User
Story 5, so no UniProt-derived file is silently short; old archives were written by
code that could write them short (#30, #31). For ZincTarget and ZincSubstances, use the
files the release uses (from ZINC's automated access, or carried over). Run the counter with read-only access to the graph
database the release is building (COSMIC and the UniProt-derived processors read it):

```bash
java -cp graph-add-links-jar-with-dependencies.jar \
  org.reactome.tools.IdentifierPairCounter -c /path/to/scratch-config.properties
```

Expected: one line per resource with its pair count, and no insertion. Compare each
count with the resource's link count in the previous release, and look into a large
gap before using it. Paste the output into the pull request that sets
`minimumIdentifierPairs`, and set each to about half, rounded down to two significant
figures.

### ZINC15 carry-over (before the next release, unless ZINC gives automated access)

Once, for real (T022). Only the previous release, `<N-1>`, counts: a file is never
carried over from an older one, nor two releases in a row (spec, Assumptions, "A
download that keeps failing"). On the release server, in a new scratch directory
(never the download job's workspace), with `<N-1>` and `<N-2>` filled in:

```bash
mkdir zinc-check && cd zinc-check
bash -eu <<'EOF'
shopt -s nullglob
base=s3://reactome/private/releases
folder=$base/<N-1>/add_links/downloads/data
older=$base/<N-2>/add_links/downloads/data
mkdir -p downloads older
aws s3 cp "$folder/files_and_sizes.txt" listed.txt
grep -E ' downloads/zinc_uniprot_ortholog\.(txt|csv)$' listed.txt || echo "NOT LISTED in <N-1>"
for name in carried_over.txt downloaded.txt; do
  if grep -qE " (downloads|\.)/$name\$" listed.txt; then
    aws s3 cp "$folder/$name" "previous_$name"
    grep zinc_uniprot_ortholog "previous_$name" || echo "neither named in $name"
  else
    echo "<N-1> lists no $name"
  fi
done
for f in zinc_uniprot_ortholog.txt zinc_uniprot_ortholog.csv; do
  aws s3 cp "$folder/$f" "downloads/$f"
  if aws s3 ls "$older/$f" >/dev/null; then
    aws s3 cp "$older/$f" "older/$f"
  else
    echo "no <N-2> copy of $f"
  fi
done
stat --printf='%s %n\n' downloads/*
sha256sum downloads/* older/*
EOF
```

Expected: both files are listed and their sizes match the listing; if `<N-1>` lists a
`carried_over.txt`, it names neither file (one it does not list is a leftover from an
earlier build and is ignored); if it lists a `downloaded.txt`, it names both with these
SHA-256s. `<N-1>` ran before FR-036, so it most likely has no `downloaded.txt`, and
whether it really downloaded the files is checked by hand: its download build's
console log must show ZincTarget and ZincSubstances downloaded (not skipped as fresh,
not failed). S3 times do not help: the download job copies every file to S3 again on
each successful build. Compare the SHA-256s with `<N-2>`'s: ZINC15 is frozen, so
identical files are expected and are a reason to read the log closely, not a verdict.
Run `ZincFileFormat.checkFile` on both files (a small scratch test that calls it, not
committed), so a saved CAPTCHA page does not qualify. Once User Story 6 has merged,
run the pair counter on them too. Record in the pull request the sizes, row counts,
SHA-256s and what the build log showed. If they qualify, and User Story 2, FR-034
(T078) and FR-035 (T081) have merged, the release carries them over through
`downloads/carried_over.txt` (T077, T078; contracts/cli.md, "Download step"), which the
summary lists under "Carried over (not downloaded)". If not, the release skips the two
resources (spec, Assumptions, "ZINC15"). Do not touch the files to make them look
fresh. Delete the scratch directory afterwards.

### Verifier sizes (before the User Story 7 change merges)

Run the new verifier on the last finished release's downloads and the listing of the
release before it, to see which files the 10% rule would stop. On the release server,
in a scratch directory, with `<N>` the last finished release:

```bash
aws s3 --no-progress cp --recursive --exclude files_and_sizes.txt \
  s3://reactome/private/releases/<N>/add_links/downloads/data/ downloads/
aws s3 cp s3://reactome/private/releases/<N-1>/add_links/downloads/data/files_and_sizes.txt .
java -jar graph-add-links-verifier-jar-with-dependencies.jar --download_directory downloads \
  --previous_listing files_and_sizes.txt -r <N>
```

Expected: a "TOO SMALL" line for each file more than 10% smaller than in release
`<N-1>`, "EMPTY" for an empty file, and "MISSING" for an expected file the downloads
of `<N>` lack. A file `<N-1>` did not list is new and passes. The S3 folder can also
hold files from earlier download runs of `<N>`, so treat a surprising line as a lead,
not a verdict. Look into each "TOO SMALL" file: genuinely smaller, or a short
download. Paste the output and what was found in the pull request, with any file that
will need an `ALLOWED_DECREASES` entry.

## 3. COSMIC checks (User Story 4, before merging)

Against the current release's graph database (read-only), confirm the first gene name is
the official symbol for a sample, including TADA2A:

```cypher
MATCH (rgp:ReferenceGeneProduct)
WHERE rgp.identifier IN ["O75478", "Q9NZK5"]
RETURN rgp.identifier, rgp.geneName
```

Expected: `O75478` (TADA2A) lists `TADA2A` first and `ADA2` only later; `Q9NZK5` (the
gene COSMIC calls ADA2) lists `ADA2` first. Check the accessions against UniProt before
relying on them. Then run the COSMIC processor before and after the change on the same
COSMIC file and report in the pull request how many accession–symbol pairs were removed
and added, with a sample of each (FR-016).

## 4. Live run (before the release that depends on it)

On the release server, with the scratch `config.properties` (`-c scratch-config.properties`
in every step). Its graph database is a scratch copy of the release's, never the
release graph: steps with `-i` write to it, and the UniProt-mapped download in step 4
reads it:

1. `java -jar … -c scratch-config.properties -d -r HGNC,COSMIC` with network access:
   expected exit 0 and a summary saying both succeeded.
2. `java -jar … -c scratch-config.properties -d -r COMSIC`: expected exit 2, nothing
   downloaded, the valid names listed.
3. Back-date the HGNC file from step 1 so it is no longer fresh
   (`touch -d '4 days ago' <download dir>/hgnc_complete_set.txt`) and keep a copy. Then
   `java -jar … -c scratch-config.properties -d -i -r HGNC` with the HGNC download URL
   pointed at a missing file (a copy of `identifier-resources.json` in a test build):
   expected exit 1, HGNC named as failed in the summary, the HGNC file byte-identical to
   the copy, and nothing inserted for HGNC in the scratch graph.
4. `java -jar … -c scratch-config.properties -d -r DbSNPGene` (a UniProt-mapped
   resource): expected exit 0 and a file whose pair count matches the previous release's
   within a few percent, proving the UniProt job-status, results and curl changes on the
   real service.
5. Do not run the production Jenkins jobs as a test: a failed download build makes the
   insertion job refuse the real release, and a passing check would insert into the
   release graph. Confirm the insertion job's gate by reading
   `checkUpstreamBuildsSucceeded` (`Jenkinsfile-Insertion:40` as #52 leaves it) only. The first time a
   real download job fails on a resource after US2, record that it stopped before its
   review and archive stages (spec, Assumptions, "Release pipeline").
6. The first full release run: expected no resource inserted from a file below its
   minimum (SC-009). Compare each resource's link count with the previous release's,
   and look into any that dropped by more than half.

Each pull request says which of these were run against the real resources, and if
not, why (CLAUDE.md).
