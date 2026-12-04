# Review rules

What a change to odk-cli must meet, for the person (or the agent) writing it and for the reviewer. The commands are
run from the repository root; see the README's [Development](README.md#development) for the setup.

## 1. Scope

- The change fits IASO's end goals: emulating and verifying submissions as the form clients would, for IASO's forms
  (README, [Scope and contributions](README.md#scope-and-contributions)).
- Where the form clients differ, ODK Collect is the reference (its engine, JavaRosa, is ours): say what Collect does,
  and show it with a compatibility case (`com.bluesquare.iaso.compatibility`).

## 2. Simple code: cyclomatic complexity

- No function above a cyclomatic complexity of **10**; aim for 7 or less (today's highest: 8).
- Check it with [lizard](https://github.com/terryyin/lizard) (Kotlin and Java), which fails above the limit:

      uvx lizard src/com src/org -C 10 -w

- Above the limit: split the function (one decision per function, an early return, a `when` mapping, a lookup table),
  don't raise the limit. Name the pieces after what they decide.
- Small functions with names that say what they do, rather than comments explaining a long one.

## 3. Tests: parametrised cases first

The tests are **cases, one row each**, run twice: on the JVM, and against the native binary (`ODK_CLI_BINARY`). A
behaviour added or fixed gets a case, not a new test method:

- `InstanceEditor*Test` (`Case`, run by `EditorCaseTest`): a form of `src/test/resources`, a saved submission or
  `NEW`, the answers, and the whole expected submission or the refusal (`CODE path: message [answer]`).
- `MainTest` (`CliCases`): the command line, its exit code, stdout and stderr.
- `compatibility/*Test`: what the engine does with a form and answers, compared to ODK Collect.

Why: one row runs the same behaviour through the Kotlin code and through `odk_cli` as IASO calls it, so a native
image problem (reflection, services, resources not configured, see the README) shows up; and every case appears in
the [test report](README.md#test), readable without the code.

- A plain unit test (no case) only for code no case can reach well: a pure helper with many inputs of its own
  (`ChoiceSuggestionsTest`'s edit distance, `AnswerChecksTest`). Say why in the test's comment.
- Each case checks the whole result: the expected XML or the full list of problems, not just "no exception" or the
  exit code. Its name says the behaviour (`"null clears an answer"`), so a red case explains itself.
- A known bug gets a case with `bug = "..."` (skipped, listed in the report), not a deleted or loosened assertion.
- Coverage: `./gradlew check` fails below 93 % of lines for `com.bluesquare.iaso` (90 % for each of `Main`,
  `EditArgs`, `InstanceEditor`); the limits are not lowered.

## 4. Mutation testing

Coverage says a line ran, not that a test would notice it being wrong. Mutation testing changes the code (a condition
flipped, a line removed, a constant changed) and checks that a test fails: a mutant that survives is a missing test.

    ./gradlew pitest        # about 30 s; build/reports/pitest/index.html

- No new surviving mutant in the code changed: each one gets a case that kills it, or a reason in the pull request
  (an equivalent mutant: the code behaves the same).
- Today: 71 % of the mutants killed overall, a test strength of 85 % (killed / covered); `InstanceEditor` 156 of 179,
  `ChoiceSuggestions` 39 of 42, `AnswerChecks` 39 of 44. Don't let these go down.
- `Main` and `EditArgs` show no coverage: `MainTest` and `UnsupportedFunctionsTest` run the command line in a child
  JVM, which PIT can't follow. For a change there, mutate by hand: change the code, run `./gradlew test --tests
  'com.bluesquare.iaso.MainTest'`, check that a case fails, then restore the file from a copy (not `git checkout`,
  which also drops what isn't committed).

## 5. The native binary

- Anything looked up by name at runtime (a JCommander converter or splitter, a `ServiceLoader` service, a resource, a
  class created by reflection) is listed in `resources/META-INF/native-image/`, and a case covers it.
- A new dependency, or a new version of one (JavaRosa...), runs the full suite against a binary built from the change:
  `scripts/test.sh` (builds `dist/dev/` with Docker).

## 6. The command line contract

IASO depends on it: the options, the exit codes, the JSON on stderr (`refused`, `errors`, `warnings`, `error`) and the
error codes.

- A change to it is said in the pull request, and updated in the README (Usage, the error codes).
- Every problem is an error with a `code`, a `path` and a `message`, in the form's order; the form's own messages
  (`jr:constraintMsg`, `jr:requiredMsg`) first.
- A new error code: a case for it, and a line in the README's list.

## 7. Test data

- Made-up data only: names (`Philippe Dupont`), codes, places, facilities. No real submission, patient, site or
  health facility, even "anonymised"; no project's form name in a form id or title.
- A form taken from a project is reduced to what the case needs, and renamed.

## 8. Before merging

    uvx lizard src/com src/org -C 10 -w      # complexity
    ./gradlew check                           # tests on the JVM, checkstyle, coverage
    ./gradlew pitest                          # mutation testing: no new surviving mutant
    scripts/test.sh                           # and the cases against the native binary

- Small commits, one topic each, each green on its own.
- The README is up to date (usage, error codes, test report link and count when republished).
