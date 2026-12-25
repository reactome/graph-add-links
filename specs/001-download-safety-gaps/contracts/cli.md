# Contract: command line behaviour

What the release team and Jenkins can rely on after this feature. Options are unchanged
(`-c`, `-d`, `-i`, `-r`, `-l`, `-h`); what changes is checking, reporting and exit status.

## Exit status

| Status | When |
|---|---|
| 0 | Every resource asked for was downloaded (or was fresh) and/or inserted, as asked. Also `-h` and `-l`. |
| 1 | At least one resource failed to download after 4 attempts, or was refused or failed when processed or inserted, or was not inserted because its download failed in this run. |
| 2 | Usage error: an unknown `-r` name (nothing was run). |

Any other non-zero status is an unexpected error (an uncaught exception), as today.

## `-r` names

- Checked before the configuration file is read and before any download or insertion.
- Exact, case-sensitive match against the names `-l` lists. Names are not trimmed.
- On any unknown name, standard error gets, and the run exits 2:

```text
Unknown resource name(s): COMSIC, cosmic (did you mean COSMIC?)
Supported resource names:
BioGPSGene
COSMIC
...
```

(One line per unknown name may carry a "did you mean" for a case-only difference; the
list after it is exactly what `-l` prints.)

## Download step (`-d`)

- A resource is tried up to 4 times (once, then 3 retries); each retry is logged as
  "attempt n of 4".
- A download fails, leaving the previous file as it was, when the server answers with
  any status but 200, with a redirect that is not followed (the message gives the status
  and the target's host only), or with a body cut short (announced length or
  chunked). See [research.md R1–R2](../research.md).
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

- A failure processing or inserting one resource no longer stops the others; it is
  recorded and the run continues.
- `-i` alone inserts whatever files are on disk, as today: that is the deliberate way to
  insert an existing file.

## Final summary

(File names, hosts and numbers in the examples on this page are illustrative.)

Logged once at the end of every run that downloads or inserts:

```text
Run finished: 51 of 53 resources succeeded.
Failed:
  COSMIC   download  4 attempts  HTTP 302 redirect to cog.sanger.ac.uk
  HGNC     insert    refused: hgnc_complete_set.txt maps 0 identifier pairs (minimum 21000)
Not inserted (download failed in this run):
  COSMIC
```

Reasons never contain query strings, user info, API keys or passwords.
