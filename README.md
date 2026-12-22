# odk-cli
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)
[![CI](https://github.com/BLSQ/odk-cli/actions/workflows/ci.yml/badge.svg)](https://github.com/BLSQ/odk-cli/actions/workflows/ci.yml)
[![Test report](https://img.shields.io/badge/test%20report-257%20passing-brightgreen.svg)](https://gistpreview.github.io/?9930b5471d2f468342d0c77c8dbaa2a6/cases.html)

`odk_cli` is a command line tool (a native binary, no JVM needed) that runs an [ODK XForm](https://getodk.github.io/xforms-spec/)
(an XLSForm, once converted) the way a form client would - [ODK Collect](https://github.com/getodk/collect),
[Enketo](https://github.com/enketo/enketo), [ODK Web Forms](https://github.com/getodk/web-forms) - to **emulate and
verify submissions** without a phone or a browser:

- fill a **new** submission from a blank form, or **edit** a saved one, with the answers given as JSON
- get the form's logic **recomputed**: preloads, defaults, calculates, relevance, repeat counts
- get the submission **checked** as the form clients do: required, constraints (with the form's own messages), types,
  choices offered (cascades included, with suggestions for a misspelt choice)
- get back the resulting submission XML, or every problem found as JSON

The engine is [JavaRosa](https://github.com/getodk/javarosa), ODK Collect's own, so Collect is the reference where the
clients differ. Enketo and ODK Web Forms implement the same spec with their own engines: most forms behave the same,
but edge cases (an XPath function, a date format...) may differ.

What it does, case by case (forms, answers, expected XML or errors, on the JVM and on the native binary):
the **[test report](https://gistpreview.github.io/?9930b5471d2f468342d0c77c8dbaa2a6/cases.html)** (257 cases on the JVM and 247 against the native binary, all passing; main as of 2026-12-04).

It is built for [IASO](https://github.com/BLSQ/iaso), to create and edit submissions server-side with the same results
as in the form clients (see [Scope and contributions](#scope-and-contributions)).

## Fast: a native binary, built with GraalVM

odk_cli is compiled ahead of time with [GraalVM Native Image](https://www.graalvm.org/latest/reference-manual/native-image/)
into a single self-contained executable (Linux amd64): no JVM to install, and no JVM startup to pay on each call.
That matters for a tool called once per submission, from a server or a script:

- a submission of a small form in about **3 ms**, against about 180 ms with `java` (the same code on a JVM, JDK 17)
- a submission of a real-life form (17 KB: 20 questions, 34 fields with their calculates and constraints) in about **9 ms**, against about 215 ms
- about 25 MB of memory, against about 75 MB

(averages of 10 runs, odk_cli 1.0.5, Linux; most of the JVM's time is its startup and class loading, not the form)

## Getting started

Download the binary (Linux amd64), or build it with the Dockerfile (see [Release](#release)):

    curl -fLo odk_cli https://github.com/BLSQ/odk-cli/releases/latest/download/odk_cli-linux-amd64
    chmod +x odk_cli

The examples below use [`examples/household.xml`](examples/household.xml), a small form; as an XLSForm:

*survey*

| type | name | label | required | constraint | constraint_message | relevant | calculation |
|---|---|---|---|---|---|---|---|
| text | head_name | Head of household | yes | | | | |
| integer | adults | Adults | yes | `. > 0` | At least one adult | | |
| integer | children | Children | | `. >= 0` | | | |
| calculate | total | | | | | | `${adults} + coalesce(${children}, 0)` |
| select_one yes_no | has_bednet | Bednet in the household? | | | | | |
| integer | bednets | How many bednets? | | `. <= ${total}` | More bednets than people | `${has_bednet} = 'yes'` | |

*choices*

| list_name | name | label |
|---|---|---|
| yes_no | yes | Yes |
| yes_no | no | No |

### Fill a new submission, get the formulas recalculated

    ./odk_cli new -x examples/household.xml \
      -a '{"head_name": "Philippe Dupont", "adults": "2", "children": "3", "has_bednet": "yes", "bednets": "2"}' \
      > submission.xml

Exit code 0, the submission XML on stdout (indented here): `total` computed, `instanceID` generated as the form clients do.

```xml
<data id="household_visit" version="1">
  <head_name>Philippe Dupont</head_name>
  <adults>2</adults>
  <children>3</children>
  <total>5</total>
  <has_bednet>yes</has_bednet>
  <bednets>2</bednets>
  <meta><instanceID>uuid:1cfde7ea-f93d-40b5-b4fa-7af23b7f50a3</instanceID></meta>
</data>
```

### Edit it: the calculates and relevance recomputed

    ./odk_cli edit -x examples/household.xml -i submission.xml -a '{"children": "5", "has_bednet": "no"}'

`total` is now 7, and `bednets` is gone: no longer relevant once `has_bednet` is no. The rest is kept as saved,
`instanceID` included.

```xml
<data id="household_visit" version="1">
  <head_name>Philippe Dupont</head_name>
  <adults>2</adults>
  <children>5</children>
  <total>7</total>
  <has_bednet>no</has_bednet>
  <meta><instanceID>uuid:1cfde7ea-f93d-40b5-b4fa-7af23b7f50a3</instanceID></meta>
</data>
```

### See what a form client would refuse

    ./odk_cli new -x examples/household.xml -a '{"adults": "0", "has_bednet": "Yes", "bednets": "9"}'

Exit code 1, and every problem found, in the form's order, as JSON on stderr: a required question left empty, a
constraint with the form's own message, a choice that isn't offered (with what was probably meant), an answer to a
question that isn't relevant.

```json
{
  "refused": true,
  "errors": [
    {"path": "head_name", "code": "REQUIRED", "message": "Answer is required"},
    {"path": "adults", "code": "CONSTRAINT", "answer": "0", "message": "At least one adult"},
    {"path": "has_bednet", "code": "UNKNOWN_CHOICE", "answer": "Yes",
     "message": "Unknown choice(s): Yes; did you mean: yes?",
     "suggestions": ["yes"], "choices": ["yes", "no"], "choices_count": 2, "choices_truncated": false},
    {"path": "bednets", "code": "NOT_RELEVANT", "answer": "9", "message": "Not relevant"}
  ]
}
```

The error codes:

- `REQUIRED`: a required question left empty, with the form's own message (`jr:requiredMsg`) if it has one.
- `CONSTRAINT`: an answer that breaks its constraint, with the form's own message (`constraint_message`) if it has
  one; constraints between questions included (`. <= ${total}`).
- `INVALID`: not a value of the question's type (`"two"` for an integer, a date that isn't one...), or one no form
  client could give (a decimal `NaN` or `Infinity`, a geopoint off the globe, a character XML can't hold).
- `UNKNOWN_CHOICE`: a choice the select doesn't offer there (its own choices, or its itemset's given the other
  answers: a cascade), with `suggestions` (a label given instead of the name, a different case or accents, the
  closest spellings) and the `choices` offered (the first 10, `choices_count`, `choices_truncated`).
- `NOT_RELEVANT`: an answer to a question that isn't relevant, given the other answers.
- `UNKNOWN_QUESTION`: no such question in the form (a misspelt name, a repeat instance the form doesn't offer).
- `NOT_A_QUESTION`: a calculate or a metadata field (`total`, `meta/instanceID`): computed, not answered.
- `READ_ONLY`: a read-only question.
- `INVALID_SUBMISSION` (`edit`): the saved submission isn't valid XML, or isn't one of this form (another root or
  form id); no `path`.
- `NOT_GENERATED` (`fake`): a required question no value could be made up for (a file, a constraint no value tried
  met), and why.

Each error has a `code`, a `path` (as in the answers), a `message` and the `answer` given, if any. Any other failure
(an unreadable form, a wrong argument) is `{"error": "..."}`, exit code 1 too.

A constraint between questions is checked too: 4 bednets for a household of 1 gives
`{"path": "bednets", "code": "CONSTRAINT", "answer": "4", "message": "More bednets than people"}`.

### Make up a test submission

    ./odk_cli fake -x examples/household.xml --seed 1 --marker fake-test

A new submission with every question a form client would show answered, for testing a form or what reads its data:
plausible values made up (names, phone numbers, places by the question's name or label; numbers within the
constraint, in a range told by their name; choices among those offered), the answers given with `-a` kept: here
`<head_name>Joseph Moreau</head_name><adults>13</adults><children>12</children>`... On stderr, what was made up:
`{"seed": 1, "generated": 5, "given": 0, "skipped": []}`. Made-up data only: no real people or places.

The full set of options and rules is below; the [test report](https://gistpreview.github.io/?9930b5471d2f468342d0c77c8dbaa2a6/cases.html)
shows many more cases (repeats, cascades, dates, `pulldata()`, languages...).

## Usage

    odk_cli new  -x form.xml [-p PREFILLED] -a ANSWERS
    odk_cli edit -x form.xml -i submission.xml [-p PREFILLED] -a ANSWERS [-k]
    odk_cli fake -x form.xml [-p PREFILLED] [-a ANSWERS] [--seed N] [--repeats MIN..MAX] [--center LAT,LON] [--marker TEXT]
    odk_cli version                              # {"version": "1.0.7", "commit": "<git sha>"}, or --version

| option | |
|---|---|
| `-x`, `--xform` | the form (XForm XML, as pyxform writes it from an XLSForm) |
| `-i`, `--instance` | `edit`: the saved submission XML |
| `-a`, `--answers` / `-af`, `--answers-file` | the answers, as JSON / a JSON file |
| `-p`, `--prefilled` / `-pf`, `--prefilled-file` | answers set first, by question name, as Collect's intent extras |
| `-c`, `--csv name=path` | a CSV attachment, for `pulldata()` and `select_one_from_file` (`jr://file-csv/name.csv`) |
| `-k`, `--keep-existing-problems` | `edit`: problems the submission already had, on questions not answered, are warnings |
| `--seed` | `fake`: same form, answers and seed, same submission (default: a random seed, printed) |
| `--repeats` | `fake`: instances of each repeat without a count, and the value of a question counting one (`jr:count`), `MIN..MAX` or `N`, up to 9999 (default `1..3`) |
| `--center` | `fake`: geopoints, traces and shapes within ~3 km of `LAT,LON` (default `0,0`) |
| `--marker` | `fake`: written to `deviceid`, `imei`, `simserial`, `subscriberid` when the form has them, unless prefilled |

**Answers** are keyed by path below the root, as in the submission XML: `{"household/population": "7"}`.

- `repeat[n]` is the n-th repeat instance (1-based), added as Collect's "Add" would: `{"child[2]/child_age": "4"}`.
- `null` or `""` clears an answer.
- Only questions: not the calculates, the metadata or the read-only ones (`NOT_A_QUESTION`, `READ_ONLY`).

**What happens**, as in a form client:

1. `new` starts from the blank form: preloads (`start`, `today`, `instanceID`...), defaults, then the prefilled answers.
   `edit` loads the saved submission instead: its repeats, metadata and attributes are kept, preloads don't run again.
2. The answers are set.
3. The calculates, relevance and repeat counts are recomputed.
4. The whole form is validated: required, constraints, types, choices.

**Output**

- Accepted: exit 0, the submission XML on stdout, without the questions no longer relevant. Values the edit didn't
  change keep their original text (a `dateTime`'s time zone offset...).
- Refused: exit 1, `{"refused": true, "errors": [...]}` on stderr, every problem found, in the form's order (see the
  [error codes](#see-what-a-form-client-would-refuse)).
- With `edit -k`: exit 0, and `{"warnings": [...]}` on stderr for the problems the submission already had.
- Any other failure: exit 1, `{"error": "..."}` on stderr.

**`fake`** walks the form as a form client steps through it, from the blank form prefilled (`-p`): each question
shown and not read-only gets the answer given (`-a`), else keeps the value it has (a default, a setvalue, `-p`), else
a made-up one the form accepts (its constraint, given the answers before it; 20 tries). Then every answer goes through
`new`. A made-up answer that an answer after it hides or breaks is left out. When `new` refuses an answer given (a
"no" made up before it hides it), the form is walked again with new values made up, up to 10 times.

- A select: a choice offered there (a cascade's filter, codes such as `1.0` as they are); a yes (`1`, `yes`, `oui`...)
  4 times in 5 when a no (`0`, `no`, `non`...) is offered too, to show what it hides; an "other" choice 1 time in 5.
- A number: in a range told by the words of its name, else of its label: a year (`annee`, `year`: the last 5), an age
  (`age`: 0..80), a percentage (`taux`, `pourcentage`, `rate`: 0..100), a large quantity (`population`, `menages`,
  `budget`, `cout`, `prix`, `montant`...: 100..5000), else a count (0..20); a repeat's count (`jr:count`) within
  `--repeats`, whatever instances the answers name (give the count with `-a` for those: `{"beds": "3", "bed[3]/size":
  "big"}`). Narrowed to the bounds JavaRosa reads from the constraint (`. >= 18 and . <= 60`, as Collect shows
  them), whole numbers only: a decimal's fractional bounds (`. >= 0.1 and . <= 0.9`) aren't met. An exact value (`. = 1`)
  isn't found.
- A date: in the last 30 days, then the next 30 for the later tries (`. > today()`). A time between 7:00 and 18:00.
- A text, by the words of its name (`telephone0` as `telephone`), else of its label: a phone number (`tel`,
  `telephone`, `phone`, `cel`...), an email (`mail`), a phrase (`autre`, `other`, `preciser`...), a code (`code`, `num`,
  `numero`, `lot`, `immat`...: `KN-4827`), a person's name (`nom`, `name`, `responsable`, `chef`...), a place (`village`,
  `localite`, `quartier`, `adresse`...), else a short sentence; in French.
- A text or a number whose constraint has `regex(., '...')`: the text above reshaped until it matches (as is,
  capitalized, without accents, in capitals, letters and digits only, letters only, digits only: `JOSEPH MOREAU` for
  `^([A-Z]{1,70}\s?)+$`), else one made from the pattern (`^[0-9]{9}$`, `^(\+?237)?[26][0-9]{8}$`,
  `^[0-9]{7}-[A-Z]{3}-[0-9]{4}$`: classes, groups, `|`, quantifiers; not look-arounds nor back-references).
- A file (image, audio, video, file): none, the question is listed in `skipped`; give a file name with `-a`
  (`{"photo": "photo.jpg"}`).
- Values agree with each other only as far as the constraints require (age groups adding up to a population: give
  them with `-a`). An org unit picker or an entity reference can't be made up: give it with `-p`. Any question left
  in `skipped` can be given with `-a`: answers given always win.

Output: the submission on stdout, exit 0, and on stderr `{"seed", "generated", "given", "skipped": [{"path",
"message"}]}`, `skipped` being the questions shown but left unanswered. Refused as `new`, plus `NOT_GENERATED` for a
required question left unanswered.

`version` prints what the binary was built from: the release (`dev` for a local build, `preview-<branch>` for a
preview) and the git commit.

Without `new`, `edit`, `fake` or `version`, odk_cli validates an entity workflow (`-y`/`-f`, see `EntityWorkflowValidator`).

## Scope and contributions

odk-cli is built for [IASO](https://github.com/BLSQ/iaso), and closely tied to it: IASO calls it to create and edit
submissions server-side (its forms, its prefilled answers, its CSV attachments for `pulldata()`), and its release
ships to IASO's Docker images. What it supports, and how, follows what IASO needs.

Some features go further and make it more specific to IASO: the entity workflow validation (without `new`/`edit`,
`-y`/`-f`) checks IASO's entity workflows, and a fuller support of entities (registration, follow-up forms, entity
lists) would follow IASO's model of them, not a generic one.

Issues and contributions are welcome, as long as they fit IASO's end goals: emulating and verifying submissions as
the form clients would, for IASO's forms. A change only another platform needs may not be accepted here.

But feel free to fork it (Apache-2.0): to run your own forms through it, to adapt it to another platform than IASO,
or to drop what is IASO-specific.

## Development

The rules a change must meet (complexity, parametrised cases, the native binary, test data) are in
[REVIEW.md](REVIEW.md); coding agents read [AGENTS.md](AGENTS.md).

### Setup

- JDK 17, for the JVM build and the tests
- Docker, to build the native binary (GraalVM, in the Dockerfile: nothing to install locally)
- [uv](https://docs.astral.sh/uv/), for the scripts (`scripts/*.py`)

The code: `src/com/bluesquare/iaso` (odk_cli: `Main`, `InstanceEditor`), `src/org/opendatakit/validate` (from ODK
Validate), the tests in `src/test`.

### Build

    ./gradlew build                              # on the JVM: compiles, tests, checks
    uv run scripts/release.py build dev          # the native binary: dist/dev/odk_cli-linux-amd64 (Docker, a few minutes)

or `docker build -t odk_cli .`: an image with the binary as `/usr/local/bin/odk_cli`, for another image to copy
(`COPY --from=odk_cli /usr/local/bin/odk_cli /usr/local/bin/odk_cli`).

### Test

**Why every case runs twice, on the JVM and against the native binary.** The code (Kotlin and Java) is tested on
the JVM: fast, debuggable, with coverage and mutation testing. But what ships is the GraalVM native image, and it
doesn't behave exactly like the JVM. Native Image compiles ahead of time only what it can see is reachable: anything
looked up at runtime by name - reflection, `ServiceLoader` services, resources - is left out unless it is listed in
`resources/META-INF/native-image/` (`reflect-config.json`, `resource-config.json`...). Several dependencies work that
way:

- JCommander creates the option converters and splitters by reflection: a new option type (as `--csv`'s
  `WholeValue` splitter) works on the JVM, and fails in the binary until the class is listed in `reflect-config.json`.
- The XML parsers (`DocumentBuilderFactory`, `XmlPullParserFactory`), the time zone rules and the logging (SLF4J)
  are found through `META-INF/services` files, which must be listed in `resource-config.json`.
- A new dependency, or a new version of one (JavaRosa...), can add such lookups.

Such a failure only shows in the binary, and only on the code path that uses it: hence the same cases against the
binary, in `scripts/test.sh` and the CI. When one fails there and not on the JVM, run the case on the JVM with the
GraalVM tracing agent to find what is missing, and add it to the config:

    java -agentlib:native-image-agent=config-merge-dir=resources/META-INF/native-image -cp ... com.bluesquare.iaso.Main new -x ... -a ...

Running them:

    ./gradlew test                               # fast: every test on the JVM
    ./gradlew check                              # + checkstyle and the minimum coverage (JaCoCo)
    scripts/test.sh [path/to/odk_cli]            # full: check, then the same cases against the native binary

- The tests are parametrised cases, one row each: a form of `src/test/resources`, a saved submission or none, the
  answers, the expected XML or errors (`InstanceEditor*Test`), or a command line with its exit code and output
  (`MainTest`). With `ODK_CLI_BINARY=path/to/odk_cli`, the same cases run against the binary.
- `com.bluesquare.iaso.compatibility`: what the engine (JavaRosa) does compared to ODK Collect (types, relevance,
  calculates, XPath functions...); `./gradlew test --tests 'com.bluesquare.iaso.compatibility.*'`.
- A case with `bug = "..."` is a known bug, skipped; `RUN_BUGS=1 ./gradlew test` runs them too.
- `./gradlew pitest`: mutation testing (about 30 s).
- CI (GitHub Actions) runs `check` and the cases against the binary built by the Dockerfile.

**The test report**: `scripts/test.sh` ends by writing `build/reports/tests/cases.html` (and `cases.md`), every case
readable without the code: its form as XLSForm tables, the answers, the expected XML or errors, its result on the JVM
and on the binary, with filters (passed, failed, skipped). To publish it, after a full `scripts/test.sh` run on `main`
(the binary built from it):

    gh gist edit 9930b5471d2f468342d0c77c8dbaa2a6 -f cases.html build/reports/tests/cases.html

The gist keeps its link (the badge and the links of this README); update the counts and the date in them. For a
report of your own (a branch), `gh gist create build/reports/tests/cases.html`, viewed at
`https://gistpreview.github.io/?<gist id>/cases.html`.

### Release

Releases are [GitHub releases](https://github.com/BLSQ/odk-cli/releases), built and published by the
[Release workflow](.github/workflows/release.yml): the binary from the Dockerfile, the command line and InstanceEditor
cases run against it, then `odk_cli-linux-amd64`, its `.sha256` and its Python wheel attached to the release. The
release notes (and the run's summary) give the lines to copy in IASO: `ODK_CLI_URL` / `ODK_CLI_SHA256` for its
Dockerfiles, or the wheel's URL for its `pyproject.toml`.

**The wheel** (`scripts/wheel.py`) holds the same binary, no Python code: a Python project installs odk_cli as any
dependency, in its environment's `bin`, the version and the checksum pinned in `uv.lock`. Linux x86_64 only, hence the
marker - elsewhere it is skipped:

```toml
[project]
dependencies = ["odk-cli ; sys_platform == 'linux' and platform_machine == 'x86_64'"]

[tool.uv.sources]
odk-cli = { url = "https://github.com/BLSQ/odk-cli/releases/download/v<version>/odk_cli-<version>-py3-none-manylinux_2_34_x86_64.whl" }
```

It is in the releases after 1.0.8.

**Official release**, for IASO's Dockerfiles: from what is on `main`.

    gh workflow run release.yml --ref main                     # the next patch: v1.0.6 -> v1.0.7
    gh workflow run release.yml --ref main -f version=1.1.0    # or a version given (Actions > Release > Run workflow)

It makes the tag (`v1.0.7`) and the release, marked latest (the download URL of "Getting started"). A version is
published once: the workflow refuses one that exists, so a checksum pinned in IASO stays valid. Then update
`ODK_CLI_URL` and `ODK_CLI_SHA256` in IASO's `docker/django/Dockerfile` and `docker/prod/Dockerfile`.

**Preview**, to try a branch in IASO before it is merged, on demand:

    gh workflow run release.yml --ref <branch>                 # or Actions > Release > Run workflow, on the branch

It publishes the pre-release `preview-<branch>` (`/`, and any character but letters, digits, `.`, `_` and `-`,
becomes `-`), replaced at the next run and removed when the branch is deleted. Its checksum changes at each run (and
its wheel's version, `0.0.0.dev<run number>`): for a local IASO only, never pinned in IASO.

A local build of a version, without publishing it: `uv run scripts/release.py build 1.0.6` (`dist/1.0.6/`).

## Origins

odk-cli started as a fork of [ODK Validate](https://github.com/getodk/validate) (Apache-2.0). It reuses Validate's
code and, like Validate, relies on [JavaRosa](https://github.com/getodk/javarosa), the form engine of ODK Collect.
Validate only checks that a form is compliant with the spec; odk-cli goes further and enters data into the form.
The Validate code (`org.opendatakit.validate.FormValidator`) is still there, extended to validate a form with answers.

## License

Apache License 2.0, see [LICENSE.md](LICENSE.md). Based on ODK Validate, by the ODK contributors.
