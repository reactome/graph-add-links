# Graph-Add-Links Constitution

**Draft**, for the team to agree or amend (with `/speckit-constitution`). Some of it is
how the repository already works; some is the aim, and says so. CLAUDE.md gives the
day-to-day practice.

## Core Principles

### I. A wrong link is worse than a missing one

Every cross-reference this pipeline inserts is shown to readers as a link out of
Reactome. A download that may be stale, truncated or an error page is refused, never
inserted: a retriever checks what it received (status, type, the columns its
processor reads) and fails with a clear message rather than leaving an older or
broken file to be used. A resource that cannot be refreshed is reported, not
silently carried over. The one exception is an explicit carry-over: when a resource
cannot be refreshed for a release, the release manager may reuse the file the previous
release downloaded and listed, never two releases in a row, once it maps at least the
minimum number of links set for that resource and passes the checks its processing
makes; the run shows it as carried over, never as fresh, and
the carry-over is recorded beside the release's downloads and in its release notes.
*Not yet true everywhere:* the shared `BasicFileRetriever`
checks no status or content type, so an error page served with a 200 would be saved.
Only some retrievers (Pharos, BioMart) check the HTTP status, and HGNC's processor
checks its columns once the file is saved.

### II. Each resource stands on its own

A resource is a retriever, a file processor and an entry in
`identifier-resources.json`. A change to one resource does not change how another
is downloaded or processed, unless the change says so and covers both. Retrievers
run in parallel: two resources that share a downloaded file must not race over it.

### III. Tests prove the change

Every change to a retriever or processor comes with unit tests, and `mvn test`
passes before a pull request is opened. A test is trusted only once it has been
seen to fail without the change. Behaviour that needs the live resource (a new
endpoint, a new key) is tried against it before the release that depends on it,
and the pull request says whether it was.

### IV. Credentials stay out of the repository

Usernames, passwords and API keys live only in `config.properties` on the machine
that runs the pipeline. They are never committed, logged or included in error
messages; the README names each property a resource needs.

### V. Specs first for feature-sized work

Work that is feature-sized (a new resource, a change to how resources are
downloaded, inserted or verified, or anything taking more than one pull request)
goes through Spec Kit, and its spec lives in `specs/`.

## Review

Every pull request gets an adversarial review before it is merged, by someone (or a session) other than its author, and the codebase gets a periodic review; CLAUDE.md says how. The review
checks the change against these principles.

## Governance

These principles take precedence over other practice in this repository. An
amendment is a pull request that changes this file, says why, and bumps the version
(MAJOR for a removed or redefined principle, MINOR for a new one, PATCH for
wording). Until it is ratified, the version stays below 1.0.0 and any amendment
bumps the MINOR version; ratifying it makes it 1.0.0.

**Version**: 0.2.0 (draft) | **Ratified**: not yet | **Last Amended**: 2026-12-29
