# Contract: `minimumIdentifierPairs` in identifier-resources.json

Every entry under `"resources"` in `src/main/resources/identifier-resources.json` gains
one required key:

```json
"HGNC": {
    "identifierType": "DatabaseIdentifier",
    "downloads": [ ... ],
    "referenceDatabase": { ... },
    "minimumIdentifierPairs": 21000
}
```

(The number is illustrative; real values come from the measurement in
[quickstart.md](../quickstart.md).)

- **Meaning**: the fewest source-to-resource identifier pairs the resource's processed
  file may map before the run refuses it (spec FR-022). A pair is one source identifier
  (usually a UniProt accession) with one resource identifier; see
  [data-model.md](../data-model.md).
- **Type**: integer, 1 or more. Missing, non-integer, or below 1 fails the resource with
  a configuration error at run time, and fails the unit test that checks every resource.
- **Setting it**: about half the pair count measured with
  `org.reactome.tools.IdentifierPairCounter` on a download run of a build that includes
  User Story 5 (quickstart §2), rounded down to two significant figures.
- **Changing it**: only in a pull request that says why (for example, the resource
  genuinely shrank) and gives the new measured count. The run never lowers it by itself
  and never compares with the previous release.
- **New resources**: must add the key in the same pull request; the unit test enforces it.

## `htmlExpected` in a download entry

Each entry in a resource's `"downloads"` array may carry `"htmlExpected": true`
(default `false`). With `false`, the shared download refuses an answer whose
`Content-Type` contains `html` (spec FR-025). Set it to `true` only for a download whose
real file is served as HTML, found by the survey in quickstart §2, and say
so in the pull request. Entries in different resources that share a `localName` (the
same file) must have the same URL and the same `htmlExpected`; a configuration test
checks this.

