# Spec: `fake`, a plausible submission for any form

Status: implemented (`Faker`, `FakeValues`, `FakerTest`); the README documents the command. Below, what was planned
and, where it differs, what was built and why.

## Why

Testing a form or a report built on its data (an OpenHEXA pipeline, a dashboard...) needs submissions with every
question answered. Writing them by hand is slow, and a script outside odk-cli guesses badly:

- It doesn't know which questions will be relevant, so it answers everything, then drops the `NOT_RELEVANT` answers
  odk-cli refuses, and tries again.
- It can't tell read-only questions from the others before odk-cli refuses them (`READ_ONLY`), so it moves them to `-p`
  and tries again.
- It writes choice codes that don't match the form (`1` for `1.0`), and has to rebuild the repeat counts (`jr:count`).

A first script for the RDC microplan forms (a health area form with 196 answers, a village form, a health facility
form) needed up to 10 `new` rounds per submission for this. odk-cli already steps through the form as a form client
does, so it can answer each question as it comes, knowing whether it is relevant, read-only, which choices it offers,
and whether the answer passes the constraint.

## Usage

    odk_cli fake -x form.xml [-p PREFILLED] [-a ANSWERS] [--seed N] [--repeats MIN..MAX] [--center LAT,LON] [--marker TEXT] [-c name=path]

- `-x`, `-p`/`-pf`, `-a`/`-af`, `-c`: as in `new`. `-a` is optional here.
- `--seed N`: same form, same options, same seed → the same submission (default: a random seed, printed on stderr,
  see Output). Dates are relative to today: the same seed gives the same offsets.
- `--repeats MIN..MAX`: how many instances of a repeat without `jr:count` (default `1..3`). A repeat with `jr:count`
  gets the count its calculate gives; a question that is itself a `jr:count` gets a value within this range (without
  it, a count made up as any integer gave the microplan form 1045 answers). Built: that value ignores the instances the
  answers name: answers in a counted repeat's later instances need the count given with `-a` too.
- `--center LAT,LON`: geopoints around it, within a few km (default `0,0`).
- `--marker TEXT`: written to `deviceid` (and `imei`/`simserial`/`subscriberid` if the form has them), to find the fake submissions
  again (default: none, the preloads as in `new`).

## What happens

1. As `new`: the blank form, its preloads and defaults, then the prefilled answers (`-p`).
2. The form is stepped through in order, as a form client would. For each question:
   - not relevant, read-only, a calculate, a note: skipped;
   - answered in `-a`: that answer;
   - with a value already (a default, a setvalue, `-p`): kept;
   - otherwise a generated one (below). If the engine refuses it (constraint), another one, up to 20 tries; then the
     question is left unanswered (an error if it is required, see Output). Built: dates try the past for the first 10
     tries, then the future.
   - a repeat prompt (`EVENT_PROMPT_NEW_REPEAT`): add instances up to the count chosen for it.
3. As `new`: the calculates, relevance and repeat counts recomputed, the whole form validated.

An answer in `-a` for a question that ends up not relevant is refused (`NOT_RELEVANT`), as in `new`: what the user
wrote is never dropped silently. Built: as the made-up answers may be why (a "no" made up before it), the form is
walked again with new values made up first, up to 10 walks; refused if the last one is.

## Generated answers

By type:

- `select_one`, `select_multiple`: among the choices the engine offers at that point (so `choice_filter` and the exact
  codes are respected), 1 to 3 for a `select_multiple`. `other`/`autre` codes chosen less often (1 in 5). Built: a
  yes (`1`, `1.0`, `yes`, `oui`, `true`) 4 times in 5 when a no (`0`, `no`, `non`...) is offered too, so that what it shows gets answered too (a random "facility not
  functional" hid the whole microplan ESS form).
- `int`, `decimal`: within the bounds read from the constraint when it is a simple one (`. >= a`, `. <= b`, `. > a`,
  `. < b`, joined with `and`), else by the name (see the README); decimals with 1 or 2 digits. Built: the bounds
  come from JavaRosa's `IntegerRangeHint` (what Collect uses); its `DecimalRangeHint` gives none, so decimals use the
  integer one. An exact value (`. = 1`) isn't read: the question ends up in `skipped`.
- `date`, `dateTime`, `time`: within the last 30 days, then the next 30. Built: JavaRosa reads no bounds from a
  date's constraint (`today()`, `date('...')`), hence the two windows; a constraint far from today isn't met.
- `geopoint`: around `--center`, with an accuracy of 5..20 m. `geotrace`/`geoshape`: a few points around it.
- `text`: by the question's name or label (first match wins, case and accents ignored):
  - `tel`, `phone`, `telephone`, `cel`, `gsm`, `mobile`... → a phone number;
  - `mail`, `courriel` → an email address on `example.org`;
  - `autre`, `other`, `preciser`, `specify` → a short phrase;
  - `code`, `num`, `numero`, `lot`, `immat`, `matricule`, `reference`... → a code (`KN-4827`);
  - `nom`, `name`, `prenom`, `responsable`, `chef`, `contact`, `agent`... → a person's name;
  - `village`, `localite`, `quartier`, `avenue`, `adresse`, `lieu`... → a place name, made up (not a real locality);
  - anything else → a short sentence.
- `barcode`: digits. `image`, `audio`, `video`, `file`: left empty (no attachment).
- `acknowledge`: `OK`. `range`: within its `start`/`end`/`step`. `rank`: the choices shuffled.

Names, places and phrases come from small lists in the code (`FakeValues`, French), not resources: nothing to list
for the native image. Phone numbers as a 10-digit local number. No real data.

## Output

As `new`:

- Accepted: exit 0, the submission XML on stdout. On stderr `{"seed": N, "generated": n, "given": n, "skipped": [...]}`,
  `skipped` being the questions left unanswered (constraint not met in 20 tries), with their path and constraint.
- Refused: exit 1, `{"refused": true, "errors": [...]}`, the error codes of `new`, plus `CONSTRAINT_NOT_MET` for a
  required question the generator couldn't answer. Built as `NOT_GENERATED` (it also covers a required file).
- Any other failure: exit 1, `{"error": "..."}`.

## Limits

- Values agree with each other only as far as the form's constraints require. Age groups adding up to a population,
  costs matching a budget: give them in `-a` (the generated answers fill the rest).
- References to real things (an org unit picker, an entity, a `pulldata()` lookup key) can't be invented: give them in
  `-p`/`-a`, or the CSV with `-c`.
- Constraints with several fields: retried, not solved; the question may end up in `skipped`. Built: `regex()` is
  solved (`FakePattern`): the plausible text reshaped, else a text made from the pattern. The production forms of
  IASO (7 accounts, 104 forms with a `regex()`, 2026-12) use ~13 patterns with variations (capitals names, phones of
  9 or 10 digits, codes); with 3 seeds each, the regex questions left unanswered went from 30 patterns to 1 (a phone
  with separators on an `int` question).

## Tests

As in AGENTS.md: cases in `FakerTest` (JVM and native binary; the options refused there too, the command itself in
`MainTest`), each checking the whole result
with a fixed `--seed`:

- every question type above, with and without a constraint;
- relevance (a question hidden by an earlier generated answer stays empty);
- `jr:count` repeats and free repeats (`--repeats`), nested repeats;
- `-a` wins over generated answers; an `-a` answer made not relevant is refused;
- `-p` on a read-only question (an org unit picker filled by the app);
- `choice_filter`, choice codes as `1.0`, `other` choices;
- a constraint the generator can't meet: in `skipped`, or `CONSTRAINT_NOT_MET` when required;
- `--marker` in `deviceid`;
- same seed, same output.

`pitest` on the new code, lizard ≤ 10. The command line is IASO's contract: README updated (Usage, options, error
codes).
