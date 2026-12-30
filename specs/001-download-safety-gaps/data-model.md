# Data model: Close download and linking safety gaps

Phase 1 of [plan.md](./plan.md). This feature stores nothing new outside the
repository; the "data" is what one run of the pipeline keeps in memory, plus one new
key per resource in `identifier-resources.json`.

## Resource (configuration)

An entry under `"resources"` in `src/main/resources/identifier-resources.json`, keyed by
its name. Existing fields are unchanged.

| Field | Type | Rule |
|---|---|---|
| name (the key) | string | Exact, case-sensitive; the only valid spellings for `-r` (FR-011). |
| `downloads` | array | Unchanged, except each entry may now carry `htmlExpected`. |
| `downloads[].htmlExpected` | boolean | **New, optional, default `false`.** `true` only for a download whose real file is served as HTML; otherwise an HTML answer is refused (FR-025). Set from one live download run (quickstart §2). |
| `referenceDatabase`, `identifierType` | object, string | Unchanged. |
| `minimumIdentifierPairs` | integer | **New, required.** At least 1. About half the pair count measured when it is set (R11). Changed only in a reviewed pull request. |

Validation: a unit test reads every resource and fails if `minimumIdentifierPairs` is
missing, not an integer, or below 1. At run time a missing or invalid value fails that
resource with a configuration error (it never defaults).

## Identifier pair count

Computed, not stored. For a resource's processed file, the number of
(source identifier, resource identifier) pairs: the sum of the sizes of the sets in
`getSourceToResourceIdentifiers()`; for OtherIdentifiers and for EnsEMBLGene,
EnsEMBLTranscript and EnsEMBLPeptide (whose processors give their mapping only per
species, since #57), the same summed over every species. It counts what the file maps,
before the creator filters anything against the graph database.

| Count | Outcome |
|---|---|
| 0 | Refused: "maps nothing" (FR-021). |
| 1 to minimum − 1 | Refused: count and minimum given (FR-022). |
| minimum or more | Accepted; passed to the creator as today. |

## Resource outcome (one run)

What the run report holds for each resource asked for, by stage.

| Field | Type | Notes |
|---|---|---|
| resourceName | string | A validated name. |
| stage | `DOWNLOAD` or `INSERT` | |
| status | `SUCCEEDED`, `FAILED`, or `NOT_RUN` | `NOT_RUN` for an insertion skipped because the download failed (FR-008). |
| attempts | integer | Downloads only: 1 to 4 (R5). |
| reason | string | For `FAILED` and `NOT_RUN`: the last failure, passed through `SafeMessages.describe` (no query strings, user info or credentials, FR-017). |
| freshFiles | list of local file names | Downloads only: the resource's files that existed before the download and whose modification time it did not change, i.e. were skipped as fresh (FR-006). Found by `RunCommand` comparing modification times, so no retriever changes. |
| carriedOverFiles | list of (local file name, release) | Downloads only: the resource's files named in `carried_over.txt`, which were not downloaded (FR-034); `RunCommand` reads the file once and matches it against the resource's `localName`s. Not in `freshFiles`. A missing file or a SHA-256 that differs from the line makes the outcome `FAILED`. |

A download skipped because its file is fresh (under 3 whole days old, the code's
`fileAge.toDays() > 2` rule) counts as `SUCCEEDED`, and its file is listed in
`freshFiles`, which the summary shows. An insertion is `SUCCEEDED` only once every write it sent has completed without
error (FR-028).

### Transitions

```text
DOWNLOAD:  (start) -> attempt n -> SUCCEEDED
                                -> failed, n < 4 -> attempt n+1
                                -> failed, n = 4 -> FAILED (reason = last failure)

INSERT:    download FAILED in this run           -> NOT_RUN
           process -> pair check -> refused      -> FAILED
                                 -> accepted -> create & insert -> every write consumed
                                                -> SUCCEEDED / FAILED
```

## Run report

Holds every resource outcome for one run; safe to write from parallel downloads
(R4); read once all downloads, or all insertions, have finished.

- **Summary** (logged once at the end, FR-006), as in contracts/cli.md, "Final
  summary": the line "Run finished: X of N resources succeeded."; then one line per
  `FAILED` resource with its stage, attempts and reason; then the `NOT_RUN` resources;
  then each file in a resource's `freshFiles`; then each file in its
  `carriedOverFiles`, with the release it came from. A section is printed only when it has
  entries, so a run where every resource succeeded and nothing was skipped as fresh
  prints the first line only, and one where every resource succeeded but some files
  were fresh or carried over still lists them.
- **Exit status** (FR-007): 1 if any outcome is `FAILED` or `NOT_RUN`, else 0. See
  [contracts/cli.md](./contracts/cli.md).

## Download (file write)

Unchanged in shape; the rule is new for two retrievers (FR-018 to FR-020):

- Content is written to `<localName>.<uuid>.part` beside the target, then moved over it
  atomically; on any failure the `.part` file is deleted and the target is untouched.
- Before writing, stale files of the same target named exactly `<localName>.<UUID>.part`
  are deleted; no other file is touched.
- The file gets the permissions a direct write would (process umask), as today.

## Download record files (in the download directory)

Read and written through one parser, `DownloadRecords` (spec FR-034 to FR-036). One
line per file, fields separated by a tab; the path is as under the download directory,
with no `downloads/` or `./`; the SHA-256 is 64 lowercase hexadecimal digits. Both
files are listed and uploaded with the release's downloads and are not size-checked.

| File | Written by | Fields | Rules |
|---|---|---|---|
| `carried_over.txt` | the release manager | path, release it came from, SHA-256 | A repeated path or malformed line is an error. The download step skips and checks each file (FR-034); the verifier checks each line against the previous release (FR-035). |
| `downloaded.txt` | the download step, after each successful download | path, release (`releaseNumber` in `config.properties`), SHA-256, UTC time | Appended, never rewritten, so it survives reruns within a release; the last line for a path counts. Never written for a fresh, carried-over or failed file (FR-036). Each line is written in a single write ending with its newline, after a newline if the file does not end with one; a malformed line (one cut short by a killed JVM) is ignored with a warning, so its file loses its record. The verifier requires every expected file to have a line for this release, or a `carried_over.txt` line (FR-037). |
