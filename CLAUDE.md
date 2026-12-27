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
  agent session or subagent given only the diff, the touched files and this
  checklist, not the author's reasoning. If your agent can't start one, ask a human.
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
  - deferred review findings on the tasks this pull request completes: each fixed
    or rejected.
- **Record** in the PR description: who reviewed (a person, or tool and model),
  what was checked, and for each finding the fix commit, the task it was deferred
  to, or why it was rejected.
  "No findings" still lists what was checked. Review again if the fixes change
  behaviour.
- **Design-only pull requests** (every changed file is under `specs/`):
  - The first review is handled as for any pull request. After it, another review is
    needed only when a fix changes a decision: anything that changes what a task
    builds, checks, downloads or inserts, or the order in which pull requests are
    delivered. Typos, formatting, links between documents and renumbering are not
    decisions.
  - Before a re-review, the person responsible for the pull request (its author, or
    whoever started the agent that wrote it) agrees a stop rule, and records it in
    the description. By default, a finding is fixed in that pull request if it would
    let wrong or stale links be inserted, let one resource's change affect another's,
    leak credentials, let a failure go unreported, or leave the release unable to
    finish or to recover by restoring a backup and resuming. The reviewer, not the
    author, says which findings meet the rule.
  - Other findings are deferred, not dropped. Each is recorded in `tasks.md` against
    the task that will implement it (or in an "Open review findings" section of the
    spec, if there is no `tasks.md` yet), with a note at the decision it would change
    in the spec or plan. A task with deferred findings is not ticked or removed until
    each is fixed or rejected in its pull request, and regenerating `tasks.md`
    carries them over.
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
