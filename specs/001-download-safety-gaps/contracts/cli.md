# Contract: command line behaviour

What the release team and Jenkins can rely on after this feature. Options are unchanged
(`-c`, `-d`, `-i`, `-r`, `-l`, `-h`); what changes is checking, reporting and exit status.

## Exit status

| Status | When |
|---|---|
| 0 | Every resource asked for was downloaded (or was fresh) and/or inserted, as asked. Also `-h` and `-l`. |
| 1 | At least one resource failed to download after 4 attempts, or was refused or failed when processed or inserted, or was not inserted because its download failed in this run. |
| 2 | Usage error: an unknown or repeated `-r` name, or an option the command line does not accept (nothing was run). |
| 3 | Unexpected error: an exception the run did not handle. |

In production (the Jenkins download job), status 1 fails the job before its review and
archive stages, and the insertion job will not start until the downloads succeed: a
failed download stops the release (spec, Assumptions, "Release pipeline"). The download
verifier, which the job runs next, fails it too on a missing or much smaller file
([Download verifier](#download-verifier-graph-add-links-verifier) below).

## `-r` names

- Checked before the configuration file is read and before any download or insertion.
- Exact, case-sensitive match against the names `-l` lists. Names are not trimmed.
- A name given more than once is refused, with exit 2 (inserting a resource twice
  would duplicate its links), and standard error gets
  `Repeated resource name(s): HGNC`. With both kinds, the "Unknown" line comes first,
  then the "Repeated" line, then the supported names.
- An option the command line does not accept (`--nope`) exits 2, with the usage text
  on standard error.
- `-l` keeps printing the line `Supported Resource Names: ` (today with a trailing
  space, which is kept) followed by one name per line: `Jenkinsfile-Insertion` finds the
  header text without the space and parses the names after it.
- On any unknown name, standard error gets, and the run exits 2:

```text
Unknown resource name(s): COMSIC, cosmic (did you mean COSMIC?)
Supported Resource Names:
BioGPSGene
COSMIC
...
```

(Each unknown name may carry a "did you mean" for a case-only difference; the
list after it is exactly what `-l` prints.)

## Download step (`-d`)

- A resource is tried up to 4 times (once, then 3 retries); each retry is logged as
  "attempt n of 4". Before each retry the resources that failed wait 1, then 5, then
  15 minutes, and the wait is logged (FR-029); a resource that always fails adds those
  21 minutes plus three more attempts of the slowest failing resource to the run.
- A download fails, leaving the previous file as it was, when the server answers with
  any status but 200, with a redirect that is not followed (the message gives the status
  and the target's host only), with an HTML page unless the resource's download entry
  has `"htmlExpected": true`, with no answer within its timeout, or with a body cut
  short (announced length or chunked). See [research.md R1, R2, R17](../research.md).
  Exceptions (research R3): Guide to Pharmacology deletes its old file first, so a
  failure leaves no file; ZINC deletes an old file it finds invalid.
- A download skipped because its file is fresh (under 3 whole days old) counts as
  succeeded and is listed in the summary as fresh, so a file put in place by hand is
  visible.
- A UniProt-mapped download fails when a batch still fails after 3 more tries (10, 30
  and 90 seconds apart), including a batch whose results cannot be parsed (research
  R9); accessions UniProt could not map are logged, not a failure.
- A timeout is on connecting and on silence between reads; only the UniProt requests
  also have an overall limit (research R17).
- Every log line and reason about a failed attempt goes through the same redaction as
  the summary: no query strings or user info.
- A download that keeps failing in the Jenkins download job (spec, Assumptions, "A
  download that keeps failing"; research R15). The release manager decides:
  - a moved URL or changed format: fix it in a reviewed pull request, run the job
    again;
  - a server that is down: run the job again later;
  - still down when the release cannot wait: copy the last good copy of each failed
    file from the newest release's S3 folder that has it
    (`<release>/add_links/downloads/data/<localName>`) into the download job's
    `downloads` folder, and run the job again: the file is skipped as fresh and listed
    so, and passes the verifier and the minimum;
  - no release has it: remove the resource from `identifier-resources.json` for this
    release, in a reviewed pull request, and restore it afterwards.

  Record in the release notes the resource, the reason, the route and, for a
  carried-over file, its release of origin, size and SHA-256; open an issue for each
  resource carried over or skipped.
- No file is ever seen partly written; a failed download leaves no `.part` file behind.

## Insert step (`-i`)

- With `-d` in the same run: a resource whose download failed is **not** inserted
  (`NOT_RUN`); the others are.
- Each resource's processed file must map at least `minimumIdentifierPairs`
  source-to-resource identifier pairs (see
  [identifier-resources.md](./identifier-resources.md)); otherwise it is refused and
  nothing is inserted for it:

```text
Refusing HGNC: hgnc_complete_set.txt maps 0 identifier pairs (minimum 21000)
Refusing COSMIC: cosmic_genes.tsv maps 812 identifier pairs (minimum 9300)
```

- A failure processing or inserting one resource no longer stops the others in the same
  run; it is recorded and the run continues. A failed write to the graph database fails
  that resource (FR-028).
- A failed insertion may leave part of that resource's data in the graph; inserting
  again without restoring duplicates links. Recovery (research R15):
  - In Jenkins: restore the backup `Jenkinsfile-Insertion` took before that resource,
    then resume from it. A resumed job copies the downloads from S3 again into its
    `downloads` folder, so it inserts what the download job last uploaded.
  - After a manual `-d -i` run: there is no per-resource backup, so back up the whole
    graph before the run and restore it whole after a failed insertion.
  - A resource refused by the pair check, or one that fails at insertion every time
    (ComplexPortal SARS, #45), fails again if resumed from. After restoring its
    backup, either:
    - skip it by resuming from the next resource, and open an issue (the default for
      a single resource). If it is the last resource, finish the job by hand: archive
      its `reports` and delete its `downloads` folder, as the archive stage would, and
      delete the last `graph.db.before.addlinks.<resource>.<release>` dump. The build
      stays marked failed;
    - lower its minimum in a pull request, if it genuinely shrank. The insertion job
      builds from the repository, so the release takes everything else merged by
      then, and the pull request gets the full review first;
    - get a good file through the download job, then resume from the resource: the
      resumed job copies it (research R15, option c). Not by uploading it to S3 by
      hand: the insertion job refuses a file whose size its listing does not give. In
      the download job's workspace: copy back from this release's S3 folder the files
      its `files_and_sizes.txt` lists, so the rerun does not fetch them all again;
      delete the refused resource's files and put a good file in their place, or leave
      them out if the source has been fixed; run the download job again, which
      verifies the files and uploads a new listing after them.
- `-i` alone inserts whatever files are on disk, as today: that is the deliberate way to
  insert an existing file.

## Download verifier (`graph-add-links-verifier`)

A separate jar, run by `Jenkinsfile-Downloads` after `--downloads` (User Story 7,
research R20):

```text
java -jar graph-add-links-verifier-jar-with-dependencies.jar \
  --download_directory downloads -r <release> [--max_decrease_percent <0-100>]
```

- Reads the previous release's `files_and_sizes.txt` from the working directory, as
  today (the job copies it there first).
- Exits 1 when any of these holds, listing each under its heading on standard error:
  - a file named by a `localName` in `identifier-resources.json` is missing ("MISSING",
    as today);
  - a file is more than `--max_decrease_percent` (10 by default) smaller than its
    line in the listing ("TOO SMALL", with both sizes, the decrease and its
    percentage);
  - the listing cannot be read, repeats a path, or has a line that is not a size and a
    path (the line is quoted);
  - a file exists but its size cannot be read.
- A listing line names a file as `downloads/<path>` (as the download job writes it) or
  `./<path>`, and is compared with `<path>` under `--download_directory`. A file no line
  names, or one listed at 0 bytes, is not size-checked.
- A `--max_decrease_percent` below 0 or above 100, or one that is not a number, exits 2
  with the usage text, before anything is checked.
- Exits 0, printing "All graph-add-links files downloaded successfully!", otherwise.
- In Jenkins the percentage comes from the download job's `MAX_DECREASE_PERCENT`
  parameter, default 10.

## Final summary

(File names, hosts and numbers in the examples on this page are illustrative.)

Logged once at the end of every run that downloads or inserts:

```text
Run finished: 45 of 47 resources succeeded.
Failed:
  FlyBase  download  4 attempts  HTTP 302 redirect to ftp.example.org
  HGNC     insert    refused: hgnc_complete_set.txt maps 0 identifier pairs (minimum 21000)
Not inserted (download failed in this run):
  FlyBase
Not downloaded, file fresh:
  ZincSubstances  zinc_uniprot_ortholog.csv
  ZincTarget      zinc_uniprot_ortholog.txt
```

Each section after the first line is printed only when it has entries. A run where
every resource succeeded still prints "Not downloaded, file fresh" when any download
was skipped as fresh, so a file put in place by hand or carried over is always shown.

Reasons never contain query strings, user info, API keys or passwords.
