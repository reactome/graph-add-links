# Periodic review: insertion into the graph database

**Date**: 2026-12-24
**Why now**: the first periodic review on `main` under CLAUDE.md ("There is no file
there yet, so the first review is due with the next pull request"), run alongside #44.
Issue #32 cites an earlier review, `docs/reviews/2026-12-22-downloads.md`, "added in the
Java 17 pull request"; no such file or pull request was found on GitHub.
**Area**: everything that turns a processor's map into nodes and relationships in the
graph database. Chosen because no review or spec has looked at it yet. Downloads, file
processors, and `Main`'s retry and exit-status logic are already covered by
`specs/001-download-safety-gaps` (open in #44), so they were left out.
**Code reviewed**: `main` at `f56c64d`; `src/` is identical on `001-download-safety-gaps`.

## Who reviewed and how

- **Code review**: a fresh Claude Code subagent (general-purpose), given only the code,
  the constitution and the CLAUDE.md checklist, with none of the reasoning from the
  session that wrote spec 001. It was read-only: no network, no database. It also ran
  `mvn -q test -Dtest='org.reactome.referencecreators.*Test,org.reactome.graphnodes.*Test'`
  on Java 11, which passes.
- **Verification**: the session that opened #44 (Claude Code, Opus 5.5) re-read the code
  behind every HIGH finding and findings 5, 7, 8, 9, 14 and 15, and confirmed them. The
  subagent's line numbers were often wrong, so every location below was checked again.
- **Dependencies**: the same session read the open Dependabot alerts and checked whether
  the vulnerable features are used.

## Checklist applied

From CLAUDE.md, adapted to insertion:

1. wrong or stale links (constitution I);
2. one resource leaking into another (II);
3. failure paths and swallowed errors;
4. credentials (IV);
5. Cypher injection;
6. whether the tests really test;
7. docs claiming more than the code does.

Severity: **HIGH** means a wrong or stale link, silent data loss, or a credential leak.
**MEDIUM** means weak failure handling, or a test gap that hides real risk. **LOW** is
clarity or minor.

**Status**: CONFIRMED means traced in the code. PLAUSIBLE means the outcome also
depends on production data or on how Neo4j behaves, which is named in the finding.

Paths below are under `src/main/java/org/reactome/`.

## Findings

| # | Sev. | Finding | Where | Status |
|---|---|---|---|---|
| 1 | HIGH | **Insertion isn't idempotent.** It always `CREATE`s new DatabaseIdentifier and ReferenceSequence nodes. The only duplicate check (`fetchOrCreate`) is an in-memory map, and the `MERGE` of the edge runs against the node just created. A second run on the same graph duplicates every node and link. Nothing removes a link that a resource has since withdrawn, and a node that curation already put in the graph is not reused. | `referencecreators/DatabaseIdentifierReferenceCreator.java:32`, `:50`; `referencecreators/ReferenceSequenceReferenceCreator.java:54`, `:73`; `graphnodes/DatabaseIdentifier.java:20-28` | Code CONFIRMED. Whether release runs ever repeat on one graph is PLAUSIBLE. |
| 2 | HIGH | **Nodes and edges load in separate steps.** Nodes are loaded in one transaction, then edges with `USING PERIODIC COMMIT 100`. An interrupted edge load leaves orphan nodes and only some of the links, and nothing checks the counts. | `DatabaseIdentifierReferenceCreator.java:44-58`; `ReferenceSequenceReferenceCreator.java:67-80` | CONFIRMED |
| 3 | HIGH | **Write results are never consumed or checked.** `session.run(...)` is called and its result dropped. Production inserts one resource per run, so the link load is the last query before `Main` calls `System.exit(0)`, and nothing consumes its result or closes the driver: a failure there is never reported. With the 4.x driver a failure would otherwise surface only on a later query, which in a multi-resource run belongs to the next resource. Driver 4.3.6's blocking `run` returns once the server acknowledges the query, so the JVM may also exit while a `USING PERIODIC COMMIT` load is still running; whether that can cut the load short is PLAUSIBLE, not shown. "Finished inserting" is logged regardless. | `DatabaseIdentifierReferenceCreator.java:58`; `ReferenceSequenceReferenceCreator.java:80`; `resource/otheridentifiers/OtherIdentifiersCreator.java:88`; `graphnodes/GraphNode.java:69`; `Main.java:85` | PLAUSIBLE: depends on driver 4.3.6 behaviour |
| 4 | HIGH | **OtherIdentifiers replaces each RGP's `otherIdentifier` list** (`SET … = split(…)`), so earlier values are lost. RGPs that have dropped out of BioMart keep stale values. The filter that would compare with existing values is commented out, and `existsInDatabase` is dead code. | `resource/otheridentifiers/OtherIdentifiersCreator.java:87` (the `SET`), `:69` (the commented-out filter), `:131` (`existsInDatabase`) | Overwrite CONFIRMED. Data loss PLAUSIBLE: depends on existing values in the graph. |
| 5 | MED | **ComplexPortalSARS and ComplexPortalSARSCov2 return `null` from `getIdentifierNodes()`.** `ReferenceCreator` then loops over null and throws. A default `-i` run therefore stops at ComplexPortalSARS (5th alphabetically), and the 48 resources after it are not inserted. (Production inserts one resource per run, so there only ComplexPortalSARS and ComplexPortalSARSCov2 fail, and the insertion job stops at the first of them.) The README lists both as supported. A failed run is not clean: before the exception, `ReferenceCreator.insertIdentifiers` has already inserted the ReferenceDatabase node (if it is new) and an InstanceEdit, and rewritten the CSV headers. | `resource/complexportalsars/ComplexPortalSARSReferenceCreator.java:22`; `resource/complexportalsarscov2/ComplexPortalSARSCov2ReferenceCreator.java:22`; `referencecreators/ReferenceCreator.java:173`; `:64-65`, `:75-76` | CONFIRMED |
| 6 | MED | **ReferenceDatabase matched by its longest name only.** An existing node whose names differ, for example "Complex Portal" vs "IntAct Complex Portal", isn't found, so a duplicate ReferenceDatabase is created. On a collision, an arbitrary node is kept. | `graphnodes/ReferenceDatabase.java:130-131` | Logic CONFIRMED. Outcome PLAUSIBLE: depends on names in the graph. |
| 7 | MED | **The CSVs fed to `LOAD CSV` are built with `String.join(",", …)`, without quoting.** A comma, quote or newline in an identifier, gene name or URL shifts columns and inserts wrong values silently. Identifiers aren't trimmed or validated before they're written. | Data lines: `referencecreators/ReferenceCreator.java:124`; `ReferenceSequenceReferenceCreator.java:110`; `OtherIdentifiersCreator.java:184`. (The fixed headers, `ReferenceCreator.java:198`, `:204`, `ReferenceSequenceReferenceCreator.java:103` and `OtherIdentifiersCreator.java:170`, are not at risk.) | Code CONFIRMED. Such values in the data PLAUSIBLE. |
| 8 | MED | **Cypher built by concatenating identifiers from downloaded files.** Each one is wrapped in `"` without escaping. A `"` or `\` breaks the query, and a crafted value could add clauses. | `graphnodes/ReferenceGeneProduct.java:285`; `graphnodes/ReferenceMolecule.java:119`; `graphnodes/ReferenceTherapeutic.java:90` | CONFIRMED |
| 9 | MED | **The ChEBI source lookup matches any ReferenceMolecule by identifier**, without checking its reference database. `Collectors.toMap` with no merge function throws on a duplicate identifier, which would stop HMDBMetabolite and every ZINC resource. | `graphnodes/ReferenceMolecule.java:25`, `:104-107` | Code CONFIRMED. Outcome PLAUSIBLE: depends on the graph data. |
| 10 | MED | **The tests don't exercise the risky parts.** No test covers the `readCSV` queries, `OtherIdentifiersCreator`, ReferenceDatabase matching, a null source list, CSV escaping or repeated runs. `ReferenceGeneProductTest` is an empty class (11 lines). The "prevents duplicate DatabaseIdentifiers" tests only prove identity within one JVM. No test touches the network or a real database (good). | `src/test/java/org/reactome/referencecreators/`, `graphnodes/ReferenceGeneProductTest.java` | CONFIRMED |
| 11 | LOW | **A static set of written CSV lines is shared by every resource and never cleared.** Harmless today, because dbIds are unique across resources. | `referencecreators/ReferenceCreator.java:24` | CONFIRMED |
| 12 | LOW | **Source-node fetchers return the whole static cache**, and `computeIfAbsent` adds empty sets to the processor's map. Later resources iterate over earlier resources' nodes. No wrong link results. | `graphnodes/ReferenceGeneProduct.java`, `ReferenceMolecule.java`, `ReferenceTherapeutic.java`; `ReferenceCreator.getIdentifierValues` | CONFIRMED |
| 13 | LOW | **A ReferenceSequence takes the gene names of the first source node mapped to it.** | `ReferenceSequenceReferenceCreator.java` (sequence cache by identifier) | CONFIRMED |
| 14 | LOW | **InstanceEdit time uses `hh`**: 12-hour, with no AM/PM, so 14:05 is stored as 02:05. The author is only a displayName string, and an unknown `personId` silently becomes "Unknown Author". | `graphnodes/InstanceEdit.java:74` | CONFIRMED |
| 15 | LOW | **Misleading environment details:** <ul><li>the error message names `auth.properties`, but the credentials come from `config.properties`;</li><li>the bolt URL is hard-coded to `localhost:7687`;</li><li>`LOAD CSV` reads `file:///<absolute path>`, which only works with Neo4j on the same host and `dbms.directories.import` allowing it (not in the README);</li><li>on an empty graph, `DbIdGenerator` fails with an unclear error.</li></ul> | `graphdb/ReactomeGraphDatabase.java:34`, `:38`; `referencecreators/ReferenceCreator.java`; `README.md` insertion section | CONFIRMED (the LOAD CSV point PLAUSIBLE: depends on Neo4j settings) |

### Checklist items with nothing found

- **Credentials (IV)**: no user name, password or connection string is logged or put in
  an exception message. Checked: `ReactomeGraphDatabase`, `ConfigParser`, and logging in
  the creators.
- **One resource leaking into another (II)**: nothing beyond findings 6, 11 and 12.
  - CSV files are named per resource.
  - Insertion runs one resource at a time, so the shared static session and
    `DbIdGenerator` are not raced.
  - Resources that share a reference database are inserted one after another, so they
    find the same node.
- **Wrong species**: none. UniProt accessions are species-specific, OtherIdentifiers
  filters by species, and Rhea, ComplexPortalHuman and Mondo key on stable IDs.

## Dependencies (Dependabot, 6 moderate alerts on `main`)

| Package | In `pom.xml` | Fixed in | Reachable here? |
|---|---|---|---|
| `org.json:json` | 20231013 | 20260719 | **Yes.** `JSONTokener` parses answers from COSMIC and Pharos servers: unbounded numeric strings can exhaust resources (DoS). |
| `log4j-core` (4 alerts) | 2.17.1 | 2.25.4 | **No, as configured.** The alerts concern socket appenders, XML layouts and the Log4j 1 bridge. `log4j2.xml` uses only `Console` and `RollingFile` with `PatternLayout`. |
| `log4j-api` | 2.17.2 | 2.25.5 | **No, as configured.** The alert is about `MapMessage` JSON serialization, which is not used. |

`log4j-api` (2.17.2) and `log4j-core` (2.17.1) are also at different versions; they
should match.

## Follow-ups proposed

Turned into issues on 2026-12-25, as CLAUDE.md asks. Spec 002 is tracked in #50, to be
started with `/speckit-specify`.

| Proposal | Covers | Kind |
|---|---|---|
| **Spec 002: idempotent, checked insertion.** <ul><li>`MERGE` on identifier and reference database;</li><li>decide how links a resource no longer gives are removed;</li><li>make an interrupted load recoverable, and check node and edge counts after each load;</li><li>consume and check every write result, and close the driver before exit;</li><li>decide whether OtherIdentifiers replaces or adds;</li><li>tests that capture the Cypher and parameters.</li></ul> | 1, 2, 3, 4, 10 | #50, for a spec (feature-sized: it changes how resources are inserted and verified). Finding 3's result checking is also in spec 001 (FR-028; open in #44). |
| Fix ComplexPortalSARS and ComplexPortalSARSCov2: implement `getIdentifierNodes()`, or remove them from `identifier-resources.json` and the README until implemented. Reject a null source list with a clear message. | 5 | #45 |
| Write insertion CSVs with commons-csv (already a dependency), and reject empty or malformed identifiers. Pass Cypher lists as parameters. | 7, 8 | #46 (or folded into spec 002) |
| Match ReferenceDatabase on a stable key (`resourceIdentifier` or displayName) and fail on more than one match. Filter the ChEBI lookup by reference database, and handle duplicates. | 6, 9 | #47 |
| Bump `org.json` to 20260719 and log4j to 2.25.5 (api and core matching); check that both still support the Java 8 source level and pass `mvn test`. | Dependencies | #48 |
| Minor clean-ups: CSV line set per instance; fetchers return only what was asked; InstanceEdit `HH`; `auth.properties` message; README notes on `LOAD CSV` and Neo4j host. | 11–15 | #49 |

## Scope: what was read

- **Rules**: `.specify/memory/constitution.md`, `CLAUDE.md`, the README insertion section.
- **Main code**:
  - `IdentifierCreator.java`;
  - `Main.java` (insertion path only);
  - `referencecreators/` (all), `graphdb/` (all);
  - `graphnodes/`, read: GraphNode, IdentifierNode, DatabaseIdentifier, ReferenceDatabase,
    InstanceEdit, ReferenceGeneProduct, ReferenceMolecule, ReferenceTherapeutic,
    ReferenceSequence, ReferenceDNASequence, Complex, Reaction, PhysicalEntity,
    `factory/ReferenceSequenceFactory`;
  - `graphnodes/`, not read: Person, Event, ReferenceRNASequence;
  - `utils/StringUtils`, `utils/ResourceJSONParser`.
- **Per-resource creators**: ComplexPortalHuman, ComplexPortalSARS,
  ComplexPortalSARSCov2, Rhea, RGD, Mondo, NCBIGene, RefSeqRNA, OMIM, HMDBMetabolite,
  PharosLigands, and `OtherIdentifiersCreator`. The rest are constructors that override
  nothing.
- **Configuration**: `identifier-resources.json`, `ReferenceDatabases.txt`,
  `log4j2.xml`, `pom.xml`.
- **Tests**: `src/test/java/org/reactome/referencecreators/` (all), `graphdb/`, `graphnodes/`.
- **Not reviewed**: `verifier/` (it checks download sizes, not inserted data; spec 001, open in #44,
  did not cover it until User Story 7 was added on 2026-12-28, after a review of #44);
  retrievers; file processors; `Main`'s download, retry and exit-status logic (all
  covered by spec 001, open in #44).
