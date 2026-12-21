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

- **`mvn test` passes.** Mockito here does not yet support the newest JDKs; on one,
  run `mvn test -DargLine=-Dnet.bytebuddy.experimental=true`.
- **Prove a test fails** before trusting it passes: undo the change and watch it
  fail.
- **Say what was tried live.** A change to how a resource is downloaded says in
  its pull request whether it was run against the real resource, and if not, why.
- **No credentials** in code, tests, logs or error messages: they belong in
  `config.properties` (see the README).
- **Independent review** before merging.
