# Periodic review: file processors

**Date**: 2026-12-30
**Why now**: CLAUDE.md's rule. The newest review, `2026-12-24-insertion.md`, is under a
month old, but 5 pull requests have merged since it (#16, #44, #51, #52, #54; #53 was
that review itself). It runs alongside #55.
**Area**: the file processors, which turn each downloaded file into pairs of a Reactome
identifier (usually a UniProt accession; sometimes a ChEBI id, a dbId or a stable id)
and the resource's identifier. Those pairs become the links readers see. A parsing bug
here inserts a wrong link directly (constitution I).
**Why this area**: no review or spec has looked at it. The 2026-12-24 review left file
processors out as "covered by spec 001", but spec 001 touches them only at the edges:
an empty or too-small map (User Story 6, where research R10 already notes that
PharmacoDB fails on some bad files only by accident, overlapping finding 5), COSMIC's
gene-name synonyms (User Story 4), and moving processor construction into
`ResourceFactory` (T013, T017). None of these looks at how a processor parses its file.
The download verifier and the retrievers were the other candidates. Spec 001 is about
to rewrite them (User Stories 1, 5 and 7, T082), so reviewing them now would mostly find
what it already plans.
**Code reviewed**: `main` at `2f2425f`.

## Who reviewed and how

- **Code review**: two fresh Claude Code subagents (general-purpose, Opus 5.5), in
  parallel. Each got only the code, the constitution, CLAUDE.md's checklist and the list
  of issues already known, and none of the reasoning of the session that ran them. They
  were read-only: no network, no database.
  - One covered the shared code (`fileprocessors/`, `otheridentifiers/`,
    `resource/otheridentifiers/`, the `utils/` they call) and the processors from BioGPS
    to HPA.
  - The other covered KEGG to ZINC, and how `ZincFileProcessorHelper` parses its CSV.
    It ran findings 2 and 3 on small sample files through the compiled processors.
- **Verification**: the session that ran them (Claude Code, Opus 5.5) re-read the code
  behind every HIGH finding, findings 4 to 11 (for 7, the HPA, FlyBase, ComplexPortal
  and CTD code), 14 and 15. It confirmed them, and lowered finding 6 from HIGH (see the
  finding). Findings 12, 13 and 16, and finding 7's other resources, are the
  subagents' alone.
- **Pull request review** at `f5d83f2` (Claude, for the author): reproduced findings 1
  to 3 and 5, confirmed the rest, and added finding 17.

## Checklist applied

From CLAUDE.md, adapted to file processing:

1. wrong or stale links: wrong column or field, an unchecked header or format, naive
   splitting, unvalidated identifiers, one-to-many mappings merged wrongly, no species
   filter (constitution I);
2. one resource leaking into another, or static state shared between them (II);
3. failure paths: rows skipped quietly, exceptions swallowed so a broken file maps in
   part;
4. credentials (IV);
5. whether the tests really test;
6. docs claiming more than the code does.

Severity: **HIGH** means a wrong or stale link, or silent loss of links, with a
concrete scenario. **MEDIUM** means weak failure handling, or a test gap that hides
real risk. **LOW** is clarity or minor.

**Status**: CONFIRMED means traced in the code. PLAUSIBLE means the outcome also
depends on the content of the real upstream file, which is named in the finding. No
upstream file was downloaded for this review.

Paths below are under `src/main/java/org/reactome/`.

## Findings

| # | Sev. | Finding | Where | Status |
|---|---|---|---|---|
| 1 | HIGH | **EnsEMBL Gene, Transcript and Peptide merge the species files with `putAll`, which replaces.** Each species' BioMart `*_uniprot` file becomes its own map. The maps are then merged in the configured species order (btaurus … dmelanogaster … hsapiens, mmusculus, rnorvegicus … xtropicalis), so when two species' files list the same accession, the later file's Ensembl ids replace the earlier ones. BioMart does list cross-species accessions: `OtherIdentifiersFileProcessor`'s own comment and test record fly gene FBgn0035148 listing mouse Q9DBG9. If a human accession appears in a later species' file, the human ReferenceGeneProduct loses its ENSG/ENST/ENSP links and gets that species' ids instead. An accession listed only in a foreign species' file gets a foreign link outright, as no reference creator filters by species. OtherIdentifiers was fixed for exactly this (it keeps species apart); these three were not. The fly/mouse case above comes out right only because mmusculus is listed after dmelanogaster. No test covers these processors. A processor that keeps species apart is not enough on its own: `UniProtDatabaseIdentifierReferenceCreator` matches by accession alone, so the fix also needs a creator limited to each species (#65 does both). | `resource/ensemblgene/EnsEMBLGeneFileProcessor.java:25-27`; same lines in `resource/ensembltranscript/EnsEMBLTranscriptFileProcessor.java` and `resource/ensemblpeptide/EnsEMBLPeptideFileProcessor.java` | Code CONFIRMED; cross-species accessions CONFIRMED in BioMart data (the fixture above). How many accessions are affected is PLAUSIBLE. |
| 2 | HIGH | **Mondo: a `[Typedef]` block takes over the last term.** Only a `[Term]` line starts a new term. Any other block header (`[Typedef]`, `[Instance]`) leaves the current term open, so the `id:`, `name:` and `xref:` lines after it are written onto that term. OBO files put Typedefs after all Terms, so the file's last Term gets a relation's id, and every DOID cross-reference on that term becomes a Mondo link to the relation's id. Reproduced on a sample file: a term `MONDO:0000002` with `xref: DOID:162`, followed by `[Typedef] id: RO:0002573`, gave `DOID:162 → RO:0002573`. | `resource/mondo/helpers/MondoOBOFileParser.java:36-43` | Code CONFIRMED (reproduced). PLAUSIBLE that it hits the real file: needs mondo.obo's last `[Term]` to have DOID cross-references. |
| 3 | HIGH | **PharmacoDB: GtoPdb ligands with no PubChem CID can all link to one compound.** Each GtoPdb ligand's "PubChem CID" is looked up in the PharmacoDB map without checking that it is non-empty. The PharmacoDB map keeps any "present" row, including one with an empty `cid`. So if `drugs_with_ids.csv` has a present row with an empty CID, every ligand without a CID links to that compound. Reproduced: ligands 2 and 3, without a CID, both linked to `PDBC9`. | `resource/pharmacodb/PharmacoDBFileProcessor.java:44-45`, `:79-83` | Code CONFIRMED (reproduced). PLAUSIBLE that it hits the real file: depends on whether `drugs_with_ids.csv` writes a missing CID as empty or as "NA". |
| 4 | MED | **PharmacoDB: when two compounds share a CID, the last row wins.** `Map.put` replaces the earlier compound with no warning, so one compound's link silently replaces another's. | `resource/pharmacodb/PharmacoDBFileProcessor.java:80-83` | CONFIRMED |
| 5 | MED | **PharmacoDB: a GtoPdb file without its version line cannot be read.** `reset()` is called without `mark()`, so a file whose first line isn't "GtoPdb Version" throws "Stream not marked". It fails loudly, so no wrong links, but a harmless format change stops the resource. `FileUtils.getCSVParser` does mark first. | `resource/pharmacodb/PharmacoDBFileProcessor.java:107-113` | CONFIRMED |
| 6 | MED | **Unzipped files are read by a fixed name, and zip entries are written by their own name.** `FileUtils.unzipFile` writes each entry under its name in the archive, but HMDB Metabolite, HMDB Protein and HPA then read a fixed name (`hmdb_metabolites.xml`, `hmdb_proteins.xml`, `proteinatlas.tsv`). If the entry is renamed, a manual run in a folder with an older extract processes the old data. In production this can't happen: the insertion job deletes and re-copies `downloads` on every run (#52), so a renamed entry fails loudly with a missing file. Lowered from HIGH for that reason. Separately, an entry named `../x` is written outside the download folder (zip-slip). | `utils/FileUtils.java:28-37`; `resource/hmdbmetabolite/HMDBMetaboliteFileProcessor.java:35`, `:97-99`; `resource/hmdbprotein/HMDBProteinFileProcessor.java:31`, `:76-78`; `resource/hpa/HPAFileProcessor.java:29`, `:54-56` | Code CONFIRMED; needs a renamed or crafted entry |
| 7 | MED | **Fixed column positions with no header check, and target identifiers not checked against their format.** HPA (columns 0, 2, 4), FlyBase (2, 5), ComplexPortal Human, SARS and SARS-CoV-2 (column 8), MGI (6), RGD (21; its file has a named header that is never read), ZFIN, Xenbase, Rhea, Open Targets (a bare comma split) and Zinc. CTD passes 11 hard-coded column names and never compares them with the file's `# Fields:` line. Most column shifts only lose links, which spec 001's User Story 6 will catch once a minimum is set. Some make wrong links: HPA builds its id as `<column 2>-<column 0>`, so moved columns give wrong ids; Xenbase and ZFIN keep a valid UniProt column while the target column moves, and the target (`XB-GENE-…`, `ZDB-GENE-…`) is never checked. HGNC, COSMIC and VGNC already find their columns by header name. | `resource/hpa/HPAFileProcessor.java:34-41`; `resource/flybase/FlyBaseFileProcessor.java:33-45`; `resource/complexportalhuman/ComplexPortalHumanFileProcessor.java:33-41`; `resource/ctdgene/CTDGeneFileProcessor.java:52-75`; `resource/mgi/MGIFileProcessor.java:34-36`; `resource/rgd/RGDFileProcessor.java:36-38`; `resource/zfin/ZFINFileProcessor.java:33-35`; `resource/xenbase/XenbaseFileProcessor.java:36-38`; `resource/rhea/RheaFileProcessor.java:33-35`; `resource/opentargets/OpenTargetsFileProcessor.java:37-40`; `resource/zinc/ZincFileProcessor.java:41-42` | No check CONFIRMED; a column change PLAUSIBLE |
| 8 | MED | **ComplexPortal drops the cross-reference's qualifier.** `replaceAll("\\(.*\\)", "")` removes it, so a Reactome cross-reference qualified `(subset)` or `(see-also)` is linked exactly like `(identity)`, as if the complexes were the same. | `resource/complexportalhuman/ComplexPortalHumanFileProcessor.java:39-41`; same in the SARS and SARS-CoV-2 processors | Code CONFIRMED; PLAUSIBLE: depends on which qualifiers appear on Reactome cross-references |
| 9 | MED | **Mondo ignores obsolete terms and the cross-reference qualifier.** The `{source=…}` qualifier is stripped, any cross-reference containing "DOID" is kept, and `is_obsolete:` is never read. DOID cross-references marked as not equivalent, or on obsolete Mondo terms, become links. | `resource/mondo/helpers/MondoOBOFileParser.java:59`, `:106-108` | Code CONFIRMED; PLAUSIBLE: depends on current mondo.obo |
| 10 | MED | **FlyBase has no organism filter.** The organism column is ignored. If the file has rows for foreign genes (for example `Hsap\…` transgenes carrying a human accession), human ReferenceGeneProducts get FlyBase links to transgene records. Its UniProt column is also not validated. | `resource/flybase/FlyBaseFileProcessor.java:33-45` | PLAUSIBLE: depends on whether such rows exist |
| 11 | MED | **OMIM keeps only rows typed exactly `gene`.** mim2gene rows typed `gene/phenotype` are real gene entries and are silently dropped. It may be intentional, but nothing says so. | `resource/omim/OMIMFileProcessor.java:46` | Code CONFIRMED; how many rows PLAUSIBLE |
| 12 | MED | **Cells holding several accessions are not split.** HPA's UniProt cell and GTP Targets' "Human SwissProt" cell can hold more than one accession (`P0DP23, P0DP24`, `P1\|P2`). The whole cell passes `isValidUniProtId` (#40), then matches nothing, so those genes are silently lost. That stays true after #40 is fixed. | `resource/hpa/HPAFileProcessor.java:38`; `resource/gtptargets/GTPTargetsFileProcessor.java:33-38` | PLAUSIBLE: depends on the files |
| 13 | MED | **Most processors have no tests.** Only HGNC, EnzymeDat, COSMIC, OtherIdentifiers, Orphanet, VGNC and the ZINC helper and format have them. Nothing tests EnsEMBL Gene/Transcript/Peptide, Mondo, PharmacoDB, HPA, HMDB, FlyBase, ComplexPortal, CTD, GTP, GlyGen, MGI, RGD, ZFIN, Xenbase, Rhea, Open Targets, Zinc, ZincSubstances, ZincTarget, PRO, OMIM or `UniProtFileProcessor`. Findings 2 and 3 would each have been caught by a one-file test, and finding 1 by a test with two species' files. | `src/test/java/org/reactome/resource/` | CONFIRMED |
| 14 | LOW | **Two unused classes.** `otheridentifiers/EnsemblBioMartFileProcessor` has the cross-species merge that OtherIdentifiers fixed, and invites reuse. `resource/complexportal/ComplexPortalFileProcessor` duplicates the three ComplexPortal processors. | `otheridentifiers/EnsemblBioMartFileProcessor.java`; `resource/complexportal/ComplexPortalFileProcessor.java` | CONFIRMED (nothing refers to either) |
| 15 | LOW | **RefSeqRNA links use NCBI's protein URL.** RefSeqRNA and RefSeqPeptide share the ReferenceDatabase "RefSeq", with accessURL `https://www.ncbi.nlm.nih.gov/protein/###ID###`, so NM_ accessions open under NCBI Protein. It is configuration, and NCBI may redirect; worth checking live. | `src/main/resources/identifier-resources.json` (RefSeqRNA, RefSeqPeptide) | Configuration CONFIRMED; the effect PLAUSIBLE |
| 16 | LOW | **Little hardening in the simplest processors, and streams left open.** ZincTarget checks only the first line and adds later lines untrimmed; PharosTargets and UCSC check nothing. GTP Ligands checks `chebiId != null` after calling `.replace` on it, so the check is dead. `Files.lines` streams and some readers are never closed (`UniProtFileProcessor`, the EnsEMBL processors, HPA, MGI, RGD, ZFIN, Xenbase, Rhea, Open Targets, Zinc, FlyBase's gzip reader, which also uses the default charset). | `resource/zinctarget/ZincTargetFileProcessor.java:37-40`; `resource/gtpligands/GTPLigandsFileProcessor.java:31-33`; `fileprocessors/UniProtFileProcessor.java:26`; `resource/flybase/FlyBaseFileProcessor.java:54-57` | CONFIRMED |
| 17 | MED | **The XSL transforms resolve external entities in the downloaded XML.** HMDB Metabolite, HMDB Protein and Orphanet transform the downloaded file (a `StreamSource` on it) with a plain `TransformerFactory.newInstance()`, setting neither `FEATURE_SECURE_PROCESSING` nor `ACCESS_EXTERNAL_DTD`. A tampered upstream file could declare an external entity (a local file or a remote DTD): its contents would land in the transformed TSV and from there in identifiers inserted into the graph, or the parse would fetch from the network. The same threat model as finding 6's zip-slip. Added by the pull request review. | `resource/hmdbmetabolite/HMDBMetaboliteFileProcessor.java:77`; `resource/hmdbprotein/HMDBProteinFileProcessor.java:56`; `resource/orphanet/OrphanetFileProcessor.java:79` | Code CONFIRMED; needs a tampered file |

**No finding** for: HGNC (columns by name, `|` split and trimmed, empty file refused);
EnzymeDat, ENZYME and ExplorEnz; COSMIC beyond spec 001's User Story 4; DbSNP (filtered
to human); BioGPS and GeneCards; GlyGen; OtherIdentifiers (kept per species, and tested);
the BioMart writer and format checks; KEGG, Monarch, NCBIGene, PDB, RefSeqPeptide and
Wormbase (thin `UniProtFileProcessor` subclasses); PharosLigands; VGNC; Orphanet; PRO
(beyond #40); ZincSubstances and the six ZINC subset processors (beyond #40 and #41). No
static state is shared between processors. No credentials are handled in this area.

**Already known, not repeated here**: #36 (pinned upstream versions), #37 (BioMart
repeated rows), #39 (ZINC listing-check stop rules), #40 (`isValidUniProtId` accepts a
string that only starts or ends with an accession), #41 (ZINC's bare-comma CSV split),
#43 (an XML transform per call), #45 (ComplexPortalSARS null source nodes), and spec
001's User Stories 4 and 6.

## Proposed follow-ups

Opened as issues on 2026-12-30, as CLAUDE.md asks.

| Proposal | Covers | Kind |
|---|---|---|
| **EnsEMBL Gene, Transcript and Peptide: keep species apart.** Join each UniProt accession only to Ensembl ids from its own species' file, as OtherIdentifiers does, with a reference creator limited to each species, and add a test with the fly/mouse fixture in both orders. Delete the unused `EnsemblBioMartFileProcessor`. | 1, 14 | #57, first: a wrong link today (fixed by #65) |
| **Mondo: parse OBO blocks properly.** End the current term at any block header, skip non-Term blocks, skip `is_obsolete: true` terms, and decide which cross-reference qualifiers count. Test with a file ending in a `[Typedef]`. | 2, 9 | #58 |
| **PharmacoDB: join on real CIDs only.** Ignore empty or "NA" CIDs on both sides, warn on a CID shared by two compounds rather than keeping the last, and fix `mark()`/`reset()`. Add a test. | 3, 4, 5 | #59 |
| **Unzip and transform safely.** Refuse an entry whose path leaves the download folder, and read the extract by the entry's real name or check that the archive has the expected entry. Turn on secure processing and refuse external DTDs and stylesheets in the XSL transforms. | 6, 17 | #60 |
| **Columns by header name.** Find columns by name where the file has a header (HPA, RGD, CTD's `# Fields:`, ComplexPortal, Xenbase, ZFIN, MGI), fail on a missing column, and check target identifiers against their format. Split multi-accession cells. | 7, 12 | #61 (one pull request per resource, as they are touched) |
| **Decide and record three behaviours**: which ComplexPortal qualifiers count as the same complex; whether FlyBase keeps only *D. melanogaster* rows; whether OMIM's `gene/phenotype` rows are wanted. | 8, 10, 11 | #62, a question for the team |
| **A test per processor**, on a small fixture in the upstream format, starting with those in findings 1 to 3 and 7. | 13 | #63 (could become a spec if it grows) |
| **Minor**: delete the unused ComplexPortal processor, close streams, remove GTP Ligands' dead check, check RefSeqRNA's URL live. | 14–16 | #64 |

Findings 1 to 3 are wrong links, so they come before the next release if they can.
Each fix changes how a resource is processed, so each pull request says whether it was
run against the real file.

## Scope: what was read

- **Rules**: `.specify/memory/constitution.md`, `CLAUDE.md`.
- **Shared code**: `fileprocessors/` (all), `otheridentifiers/` (all but `retrievers/`),
  `resource/otheridentifiers/OtherIdentifiersFileProcessor.java`, `utils/FileUtils`,
  `utils/UniProtUtils`, `utils/StringUtils`, `utils/zinc/ZincFileProcessorHelper` (CSV
  parsing only), `utils/zinc/ZincFileFormat`, `Main.getFileProcessor`.
- **Per-resource processors**, with any helpers in the same package: every resource
  under `resource/`, 55 processors (counting the unused `complexportal`).
- **Also read, to check a finding**: `UniProtDatabaseIdentifierReferenceCreator` (no
  species filter), `MondoReferenceCreator` (adds the `DOID:` prefix), the two HMDB XSL
  files, `orphanet_transform.xsl`, `identifier-resources.json`, `Jenkinsfile-Insertion`
  (the fresh copy that limits finding 6).
- **Tests**: those of HGNC, EnzymeDat, COSMIC, OtherIdentifiers, Orphanet, VGNC and ZINC.
- **Not reviewed**: the real upstream files (no network), so every PLAUSIBLE status
  above needs a look at the live file; the OtherIdentifiers helpers and
  `OtherIdentifiersCreator`; retrievers, reference creators and the verifier.
