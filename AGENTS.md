# Instructions for coding agents

odk-cli runs ODK XForms as a form client would (fill, edit, recalculate, validate submissions), for IASO. Start with
the [README](README.md): usage, then Development (setup, build, test).

While coding, follow [REVIEW.md](REVIEW.md); the reviewer checks the same rules:

- keep functions simple: cyclomatic complexity 10 at most (aim for 7), checked with
  `uvx lizard src/com src/org -C 10 -w`; split a function rather than raise the limit
- test with parametrised cases (a row in `InstanceEditor*Test`, `MainTest` or `compatibility/*Test`), so each runs on
  the JVM and against the native binary; a plain unit test only for a helper no case can reach, saying why
- mutation testing: `./gradlew pitest`, no new surviving mutant in the code changed (a case that kills it);
  `Main`/`EditArgs` by hand (PIT can't follow the child JVM of `MainTest`)
- each case checks the whole result (the expected XML or every problem), and a known bug is a case with `bug = "..."`
- anything found by name at runtime (reflection, services, resources) is listed in
  `resources/META-INF/native-image/`
- the command line (options, exit codes, JSON, error codes) is IASO's contract: update the README when it changes
- made-up test data only

Fast loop after each change: `./gradlew test` (or `--tests` for the class touched) and lizard. Before saying a change
is done: `./gradlew check`, `./gradlew pitest`, and `scripts/test.sh` when a dependency, an option or something looked up at runtime
changed.
