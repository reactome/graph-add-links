# Quickstart: validating "Close download and linking safety gaps"

How to check each user story works, from unit tests to a live run. Behaviour is
defined in [contracts/cli.md](./contracts/cli.md); terms in [data-model.md](./data-model.md).

## Prerequisites

- Java 11 and Maven, as CI uses (`.github/workflows/tests.yml`). On a newer JDK add
  `-DargLine=-Dnet.bytebuddy.experimental=true` to `mvn test`.
- For the live checks only: the release server, its `config.properties`, the downloaded
  files from the current release run, and read access to the release's graph database.

## 1. Unit tests (every pull request)

```bash
mvn test
```

Expected: all tests pass, none touches the network or a graph database. For each story
the pull request names its new tests and shows each one failing on the code without the
change (SC-006), for example by reverting the main-code commit and rerunning
`mvn test -Dtest=<TestClass>`.

| Story | Tests that prove it |
|---|---|
| 1 | Shared download against a local server answering 404, 500, 204, an `http`→`https` 301, a 200 with `text/html` (refused, and accepted when the entry has `htmlExpected`), and a chunked body cut short: the existing file is unchanged, no `.part` file is left, and the message has no query string. A normal 200 is saved byte for byte; the request sends `Accept: */*`. FlyBase's listing: an error status fails, an HTML listing does not. Entries sharing a `localName` agree on URL and `htmlExpected`. |
| 2 | Run logic with fake retrievers and zero waits: one always failing (4 attempts, exit 1, named in summary), one failing once (exit 0), waits asked for only for failed resources and in the order 1, 5, 15 minutes, many failing in parallel repeated 100 times (none lost), download failure skips insertion of that resource only, a failed write to the graph fails that resource and not the next. `Main.exitStatusFor` gives 3 for an unexpected exception. |
| 3 | `-r COMSIC`, `-r COSMIC,Nope`, `-r cosmic`, `-r ""`, `-r " HGNC"`, `-r HGNC,HGNC`: exit 2, nothing run, message as in the contract; known names run. |
| 4 | COSMIC processor with fake ReferenceGeneProducts: primary-name match linked, synonym-only match not, no names not, two products on one accession each contribute their primary name, nothing matching refused. |
| 5 | Each UniProt retriever made to fail after part of its content: previous file unchanged, no file created when there was none, a stale `.part` from a killed run removed, curl failure or job `ERROR`, `FAILED` or `ABORTED` fails the download, job `NEW` keeps polling, a results answer that is an error, HTML or empty fails, `failedIds` are logged, every curl call carries its timeouts. The FlyBase listing and both Pharos requests fail against a server that never answers (timeouts set to a second in the test). |
| 6 | Pair check with fake processors: 0 refused, below minimum refused with count and minimum, at minimum accepted, refused resource not inserted and others still are. Every resource in `identifier-resources.json` has a valid minimum. |

## 2. Live measurements (once each, on the release server)

### Content types (before the User Story 1 change merges)

For every download URL in `identifier-resources.json` that the shared download fetches,
record the content type of a real GET (not `curl -sI`: some servers answer HEAD
differently), with the header this feature sends:

```bash
curl -s -L -o /dev/null -w '%{http_code} %{content_type}\n' -H 'Accept: */*' "$URL"
```

Some need their own handling, and are checked through their retriever instead of a bare
`curl`: COSMIC (signed URL from an authenticated request), FlyBase (file name read
from the listing), and resources behind a login (`AuthenticationBasicFileRetriever`).
Pharos, the UniProt mapping and BioMart do not use the shared download, so the HTML
check does not apply to them. List the downloads whose real file is served as HTML.
Those, and only those, get `"htmlExpected": true` (contracts/identifier-resources.md).
Paste the survey in the pull request. Without this, a resource served as HTML would
stop every release.

### Minimums (User Story 6)

After a download run, with the new jar:

```bash
java -cp graph-add-links-jar-with-dependencies.jar \
  org.reactome.tools.IdentifierPairCounter -c /path/to/config.properties
```

Expected: one line per resource with its pair count, and no insertion. Paste the output
into the pull request that sets `minimumIdentifierPairs`, and set each to about half,
rounded down to two significant figures.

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

On the release server, in a scratch download directory. Any step with `-i` runs against a
scratch graph database (a copy of the release's, configured in a separate
`config.properties`), never the release graph:

1. `java -jar … -d -r HGNC,COSMIC` with network access: expected exit 0 and a summary
   saying both succeeded.
2. `java -jar … -d -r COMSIC`: expected exit 2, nothing downloaded, the valid names listed.
3. `java -jar … -c scratch-config.properties -d -i -r HGNC` with the HGNC download URL pointed at a missing file
   (a copy of `identifier-resources.json` in a test build): expected exit 1, HGNC named
   as failed in the summary, the previous HGNC file unchanged and HGNC not inserted.
4. `java -jar … -d -r DbSNPGene` (a UniProt-mapped resource): expected exit 0 and a
   file whose pair count matches the previous release's within a few percent, proving the
   UniProt job-status and curl changes on the real service.
5. The Jenkins download job with one resource made to fail (as in step 3): expected the
   job to fail before its review and archive stages, and the insertion job to refuse to
   start (spec, Assumptions, "Release pipeline"). Until the ZINC15 resources (#38) are
   removed or fixed, the job fails on them too; check the summary names the resource
   made to fail as well as them.
6. The first full release run: expected no resource inserted with zero links (SC-009).
   Compare each resource's link count with the previous release's, and look into any
   that dropped by more than half.

Each pull request says which of these were run against the real resources, and if
not, why (CLAUDE.md).
