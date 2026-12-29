# Working in this repository

Day-to-day guidance for anyone, human or agent, changing this repository. The
principles are in [`.specify/memory/constitution.md`](.specify/memory/constitution.md);
where this file and the constitution disagree, the constitution wins.

## Specs first: use Spec Kit

Work that is feature-sized goes through Spec Kit before any code, and the specs
live in `specs/` so the team can read what was decided and what is done.

- **Feature-sized** means: a new resource, a change to how resources are
  downloaded, inserted or verified, or anything that will take more than one
  pull request.
- **The sequence** is `/speckit-specify` → `/speckit-plan` → `/speckit-tasks`, then
  implementation task by task (`/speckit-implement`, or by hand).
- **Keep `tasks.md` current.** The pull request that completes a task ticks it
  and adds the PR number, in the same pull request rather than afterwards.
  Continuing work that already has a spec means adding or ticking a task in that
  spec, not working off-spec.
- **A single-PR fix** (one resource's changed file format, say) needs no new
  spec, but its description names the spec it belongs to, if any.

## Before pushing

- **`mvn test` passes.** CI runs it on every pull request
  (`.github/workflows/tests.yml`, on Java 11 as the release server's Jenkins
  builds); run it before pushing so CI finds nothing new. Mockito here does not
  yet support the newest JDKs; on one, run
  `mvn test -DargLine=-Dnet.bytebuddy.experimental=true`.
- **Prove a test fails** before trusting it passes: undo the change and watch it
  fail.
- **Say what was tried live.** A change to how a resource is downloaded says in
  its pull request whether it was run against the real resource, and if not, why.
- **No credentials** in code, tests, logs or error messages: they belong in
  `config.properties` (see the README).

## Pull requests: adversarial review before merging

Every pull request is reviewed before it is merged, small fixes included; scale
the depth to the change. The reviewer's job is to break the change, not approve it.

- **Who**: not the person or session that wrote the change. A human, or a fresh
  agent session or subagent, given:
  - every time: the diff, the touched files and this checklist, not the author's
    reasoning;
  - if the code or design the pull request touches has open review findings in
    any spec: those findings;
  - for a design-only pull request: the "Design-only pull requests" rules below,
    and in a re-review, the earlier findings with, for each, its fix or why it
    was rejected.

  If your agent can't start one, ask a human.
- **Checklist** (at least):
  - wrong or stale links: could a failed, partial, redirected or error-page
    download be processed and inserted as if it were real (constitution I)?
  - one resource's change leaking into another's download, file or processing;
    two resources racing over a shared file while retrievers run in parallel (II);
  - failure paths: timeouts, empty or odd files, changed columns or formats,
    errors swallowed into "nothing to insert";
  - credentials: nothing committed, logged or put in an error message (IV);
  - tests: do they fail without the change? Unit tests must not touch the
    network or a live graph database;
  - docs (README, `identifier-resources.json` comments, the PR description)
    claiming more than the code does;
  - open review findings, in any spec, that this pull request's work touches:
    each fixed or rejected, and removed from the list.
- **Record** in the PR description: who reviewed (a person, or tool and model),
  what was checked, and for each finding the fix commit or why it was rejected
  (or, in a re-review of a design-only pull request, that a finding the reviewer
  marked was left open, as below). "No findings" still lists what was checked.
  Review again if the fixes change behaviour.
- **Design-only pull requests** (every changed file is under `specs/`):
  - Every finding of the first review is fixed or rejected, as for any pull
    request. After that, a fix calls for another review unless the finding it fixes
    was only about typos, formatting, links between documents or numbering and the
    fix changes only those, not what any requirement or task means; if in doubt,
    review again.
  - In a re-review, every finding is fixed, or rejected with the reason, in that
    pull request, unless the reviewer marks it as one that may stay open: it would
    not let wrong or stale links be inserted, let one resource's change affect
    another's, leak credentials, let a failure go unreported, or leave the release
    unable to finish or to recover by restoring a backup and resuming.
  - Findings left open are added, in the same pull request, to a
    `## Open review findings` section of the feature's `spec.md`, each naming the
    part of the design it concerns; adding them does not call for another review.
    A later pull request whose work touches that part fixes or rejects it and
    removes it from the list. The feature's `tasks.md`, once it exists, has a task
    "Open review findings in spec.md resolved", ticked only when the list is empty.
- Merge with a merge commit, then delete the branch.

## Periodic review

- At least every 5 merged pull requests or monthly, whichever comes first, review
  the whole codebase or one area of it with fresh eyes (the same adversarial
  stance and checklist), then turn the findings into specs, issues or fixes.
  Record the review in `docs/reviews/YYYY-MM-DD-<area>.md`.
- **Whoever opens a pull request checks whether one is due**: look at the newest
  file in `docs/reviews/`; if it is over a month old, or 5 or more pull requests
  have merged since (`gh pr list --state merged --search "merged:>YYYY-MM-DD"`),
  run the periodic review before or alongside this pull request. There is no
  file there yet, so the first review is due with the next pull request after
  the one that added this rule.
