#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.10"
# ///
"""The test cases as a document: each case by its name with its result on the JVM and against the native binary, its
details collapsed - the form (as XLSForm-like survey and choices sheets, see xlsform_view.py, and its XML), the saved submission, the answers, the expected response or refusal, the command line.
From what `scripts/test.sh` leaves in build/: the JUnit XML results (test-results/{test,native}/) and the cases' inputs
(test-cases/, see CaseRecord.kt). Writes build/reports/tests/cases.md, and cases.html beside it.
With --summary FILE, also appends a short version to FILE: the counts per run and per class side by side, and the
cases that didn't pass everywhere (the CI workflow's job summary, $GITHUB_STEP_SUMMARY, which takes at most 1 MiB).

    uv run scripts/test_report.py
    uv run scripts/test_report.py --summary "$GITHUB_STEP_SUMMARY"
"""

import argparse
import html
import json
import os
import pathlib
import re
import shlex
import sys
import xml.dom.minidom
import xml.etree.ElementTree as ElementTree
from dataclasses import dataclass, field

from xlsform_view import xlsform

ROOT = pathlib.Path(__file__).resolve().parent.parent
RESOURCES = ROOT / "src/test/resources"
CASES = ROOT / "build/test-cases"
RUNS = {"JVM": ROOT / "build/test-results/test", "binary": ROOT / "build/test-results/native"}
TARGET = ROOT / "build/reports/tests/cases.md"
# the test classes of com.bluesquare.iaso.compatibility: what the engine (JavaRosa) does, compared to ODK Collect
COMPATIBILITY = set()
SUITES = {
    False: ("odk_cli", "What odk_cli adds to the engine: new, edit, repeats, pulldata(), the command line."),
    True: (
        "Compatibility with ODK Collect",
        "What the engine (JavaRosa, as odk_cli runs it) does with forms and answers, pinned: types, text, meta, "
        "relevance, choices, calculates, languages. A known bug is where it differs from what Collect would save.",
    ),
}
# a parametrised case is reported as `run[its name]`
CASE = re.compile(r"^run\[(.*)\]$", re.S)
MARKS = {"passed": "✅", "failed": "❌", "skipped": "⏭️"}
SKIPPED_NOTE = (
    "⏭️ skipped: a known bug (its reason is given). The case states the behaviour we want, so it is probably a test "
    "we want to pass: it runs again once the bug is fixed (`bug = ...` removed). `RUN_BUGS=1` runs it now, to see "
    "what happens today."
)
# what each test class is about, first in the document
CLASSES = {
    "InstanceEditorEditTest": "edit: answers set on a saved submission, recomputed and validated",
    "InstanceEditorNewTest": "new: a submission from the blank form, prefilled then answered",
    "InstanceEditorRepeatsTest": "repeats: the instances the answers name, created or refused",
    "InstanceEditorPulldataTest": "pulldata(): lookups in the form's CSV attachments",
    "ChoiceSuggestionsTest": "what an unknown choice may have meant: folding, spelling distance, the hint, truncated",
    "MainTest": "the command line as IASO calls it: arguments, exit code, stdout, stderr",
    "FakerTest": "fake: a submission with plausible answers made up, from a seed; the answers given win",
    "TypesTest": "answers against the question's type: what each takes, as what, and what it refuses",
    "MetaTest": "what the engine fills itself: preloads, once(), instanceName, instanceID on new and on edit",
    "RelevanceTest": "relevance and requirement from other answers: hidden groups, required expressions, jr:count",
    "ChoicesTest": "choices as recent pyxform writes them: secondary instances, choice_filter, select_one_from_file",
    "CalculatesTest": "calculates without a number: an empty answer, a division by zero - NaN saved empty, Infinity as such",
    "LanguagesTest": "a form in several languages: labels and messages from the default one, answers as choice names",
    "TextTest": "text from the field: accents, emojis, right-to-left, XML's own characters, choice names as given",
    "FunctionsTest": "the XPath functions by family - text, numbers, dates, geo, selects, repeats - against values computed elsewhere",
    "UnsupportedFunctionsTest": "functions and formats the engine (and so Collect) doesn't have: the form can't be filled",
}


@dataclass
class Block:
    """A titled piece of a case's details: code (with its language), text, collapsed or not, or a form - its sheets as
    tables (title, headers, rows), shown, its XML collapsed under them."""

    title: str
    text: str
    language: str = ""
    collapsed: bool = False
    tables: list[tuple[str, list[str], list[list[str]]]] = field(default_factory=list)


@dataclass
class Case:
    klass: str
    name: str
    results: dict[str, tuple[str, str]] = field(default_factory=dict)  # run → (status, message)
    seconds: dict[str, float] = field(default_factory=dict)  # run → the case's time, as JUnit gives it
    blocks: list[Block] = field(default_factory=list)
    outcome: str = ""  # what the case expects: `edit → saved`, `new → created`, `new → refused: REQUIRED`...


def results(folder: pathlib.Path) -> dict[tuple[str, str], tuple[str, str, float]]:
    """(class, case) → (passed/failed/skipped, the skip or failure message, its time in seconds)"""
    found = {}
    for path in sorted(folder.glob("TEST-*.xml")):
        for case in ElementTree.parse(path).getroot().iter("testcase"):
            name = CASE.sub(r"\1", case.get("name", ""))
            klass = case.get("classname", "").rsplit(".", 1)[-1]
            if ".compatibility." in case.get("classname", ""):
                COMPATIBILITY.add(klass)
            problem = case.find("failure") if case.find("failure") is not None else case.find("error")
            skipped = case.find("skipped")
            seconds = float(case.get("time") or 0)
            if problem is not None:
                found[klass, name] = ("failed", (problem.get("message") or problem.text or "").strip(), seconds)
            elif skipped is not None:
                message = skipped.get("message") or ""
                found[klass, name] = ("skipped", message.removeprefix("org.junit.AssumptionViolatedException: "), seconds)
            else:
                found[klass, name] = ("passed", "", seconds)
    return found


def pretty_xml(text: str) -> str:
    try:
        compact = re.sub(r">\s+<", "><", text.strip())
        lines = xml.dom.minidom.parseString(compact).documentElement.toprettyxml(indent="  ").splitlines()
        return "\n".join(line for line in lines if line.strip())
    except Exception:
        return text.strip()


def pretty_json(text: str) -> str:
    try:
        return json.dumps(json.loads(text), indent=2, ensure_ascii=False)
    except ValueError:
        return text.strip()


def identity(root) -> str:
    """<data> id basic, version 1: what tells a form, and the form a submission is of (the root in backticks)"""
    parts = [f"`<{root.tag.rsplit('}', 1)[-1]}>`"]
    parts += [f"{key} {root.get(key)}" for key in ("id", "version") if root.get(key) is not None]
    return " ".join(parts[:1]) + (" " + ", ".join(parts[1:]) if parts[1:] else ", no id")


def form_identity(text: str) -> str:
    try:
        instance = next(
            element for element in ElementTree.fromstring(text).iter("{http://www.w3.org/2002/xforms}instance")
            if element.get("id") is None
        )
        return identity(next(iter(instance)))
    except Exception:
        return "not readable"


def submission_identity(text: str) -> str:
    try:
        return identity(ElementTree.fromstring(text))
    except ElementTree.ParseError:
        return "not XML"


def form(name: str) -> Block:
    path = RESOURCES / name
    if not path.exists():
        return Block(f"form: {name}", f"(no {name} in src/test/resources)", collapsed=True)
    text = path.read_text()
    try:
        (survey_headers, survey), (choices_headers, choices) = xlsform(text)
        tables = [("survey", survey_headers, survey)] + ([("choices", choices_headers, choices)] if choices else [])
    except Exception as e:  # a form the view doesn't understand (or not XML: a test of that): its XML only
        tables = [("survey", ["(not shown)"], [[f"{type(e).__name__}: {e}"]])]
    return Block(f"form: {name} ({form_identity(text)})", text.strip(), "xml", collapsed=True, tables=tables)


def editor_blocks(case: dict) -> list[Block]:
    blocks = [form(case["form"])]
    blocks.append(
        Block(f"saved submission (edit; {submission_identity(case['saved'])})", pretty_xml(case["saved"]), "xml")
        if case.get("saved")
        else Block("saved submission", "none: new, from the blank form")
    )
    if case.get("prefilled", "{}") != "{}":
        blocks.append(Block("prefilled answers", pretty_json(case["prefilled"]), "json"))
    blocks.append(Block("answers", pretty_json(case["answers"]), "json"))
    for name, content in case.get("csvs", {}).items():
        blocks.append(Block(f"CSV attachment `{name}`", content, "csv"))
    if case.get("keepExistingProblems"):
        blocks.append(Block("option", "keep existing problems (`-k`): problems already saved are warnings"))
    if case.get("expected"):
        blocks.append(Block("expected submission", pretty_xml(case["expected"]), "xml"))
    else:
        blocks.append(Block("expected: refused", "\n".join(case.get("refused", [])), "text"))
    if case.get("warnings"):
        blocks.append(Block("expected warnings", "\n".join(case["warnings"]), "text"))
    return blocks


def fake_blocks(case: dict) -> list[Block]:
    blocks = [form(case["form"]), Block("options", "odk_cli fake " + shlex.join(case["options"]), "sh")]
    if case.get("prefilled", "{}") != "{}":
        blocks.append(Block("prefilled answers", pretty_json(case["prefilled"]), "json"))
    if case.get("answers", "{}") != "{}":
        blocks.append(Block("answers", pretty_json(case["answers"]), "json"))
    for name, content in case.get("csvs", {}).items():
        blocks.append(Block(f"CSV attachment `{name}`", content, "csv"))
    if case.get("expected"):
        blocks.append(Block("expected submission", pretty_xml(case["expected"]), "xml"))
        blocks.append(Block("expected summary (stderr)", pretty_json(case.get("summary") or "{}"), "json"))
    elif case.get("error"):
        blocks.append(Block("expected: error", case["error"], "text"))
    else:
        blocks.append(Block("expected: refused", "\n".join(case.get("refused", [])), "text"))
    return blocks


def fake_outcome(case: dict) -> str:
    if case.get("expected"):
        summary = json.loads(case.get("summary") or "{}")
        return f"fake → created, {summary.get('generated', 0)} made up, {len(summary.get('skipped', []))} skipped"
    if case.get("error"):
        return "fake → error"
    return f"fake → refused: {codes(case.get('refused', []))}"


def cli_blocks(case: dict) -> list[Block]:
    args = case["args"]
    blocks = [form(arg.split("res:", 1)[1]) for arg in args if "res:" in arg and arg.endswith(".xml")]
    blocks.append(Block("command", "odk_cli " + shlex.join(args), "sh"))
    for name, content in case.get("files", {}).items():
        language = pathlib.Path(name).suffix.lstrip(".")
        pretty = {"xml": pretty_xml, "json": pretty_json}.get(language, str.strip)(content)
        blocks.append(Block(f"file `tmp:{name}`", pretty, language))
    blocks.append(Block("expected exit code", str(case["exitCode"])))
    if case.get("stdout"):
        blocks.append(Block("expected stdout", pretty_xml(case["stdout"]), "xml"))
    if case.get("stderr"):
        blocks.append(Block("expected stderr", pretty_json(case["stderr"]), "json"))
    return blocks


def codes(errors: list[str]) -> str:
    """the problem codes, each once, in order: `CONSTRAINT, REQUIRED`"""
    return ", ".join(dict.fromkeys(error.split(" ", 1)[0] for error in errors))


def editor_outcome(case: dict) -> str:
    command = "edit" if case.get("saved") else "new"
    if not case.get("expected"):
        return f"{command} → refused: {codes(case.get('refused', []))}"
    warnings = case.get("warnings", [])
    return f"{command} → {'saved' if command == 'edit' else 'created'}" + (f", warning {codes(warnings)}" if warnings else "")


def cli_outcome(case: dict) -> str:
    args = case["args"]
    command = f"odk_cli {args[0]}" if args and not args[0].startswith("-") else "odk_cli"
    try:
        stderr = json.loads(case.get("stderr") or "{}")
    except ValueError:
        stderr = {}
    if case["exitCode"] == 0:
        warnings = [f"{warning['code']} " for warning in stderr.get("warnings", [])] if isinstance(stderr, dict) else []
        return f"{command} → exit 0" + (f", warning {codes(warnings)}" if warnings else "")
    if isinstance(stderr, dict) and stderr.get("refused"):
        refused = codes([f"{error['code']} " for error in stderr.get("errors", [])])
        return f"{command} → exit 1, refused: {refused}"
    if isinstance(stderr, dict) and "error" in stderr:
        return f"{command} → exit 1, error"
    return f"{command} → exit {case['exitCode']}"


def collect() -> tuple[list[str], dict[str, list[Case]]]:
    runs = {run: results(folder) for run, folder in RUNS.items() if folder.is_dir()}
    if not runs:
        sys.exit("No test results: run scripts/test.sh first")
    summary = [
        f"{run}: " + ", ".join(f"{sum(1 for value in found.values() if value[0] == status)} {status}" for status in MARKS)
        + f", {duration(sum(value[2] for value in found.values()))}"
        for run, found in runs.items()
    ]
    recorded = {}
    for path in CASES.glob("*/*.json"):
        case = json.loads(path.read_text())
        recorded[path.parent.name, case["name"]] = case
    classes: dict[str, list[Case]] = {}
    seen = set()
    for found in runs.values():  # the cases in the order the runs reported them
        for klass, name in found:
            if (klass, name) in seen:
                continue
            seen.add((klass, name))
            case = Case(klass, name)
            for run, run_found in runs.items():
                status, message, seconds = run_found.get((klass, name), ("", "", 0.0))
                case.results[run], case.seconds[run] = (status, message), seconds
            if (klass, name) in recorded:
                details = recorded[klass, name]
                kind = "args" if "args" in details else "options" if "options" in details else "editor"
                case.blocks = {"args": cli_blocks, "options": fake_blocks, "editor": editor_blocks}[kind](details)
                case.outcome = {"args": cli_outcome, "options": fake_outcome, "editor": editor_outcome}[kind](details)
            classes.setdefault(klass, []).append(case)
    order = list(CLASSES) + sorted(set(classes) - set(CLASSES))
    order.sort(key=lambda klass: klass in COMPATIBILITY)  # stable: odk_cli's classes, then the compatibility suite
    return summary, {klass: classes[klass] for klass in order if klass in classes}


def runs_of(classes: dict[str, list[Case]]) -> list[str]:
    return list(next(iter(classes.values()))[0].results)


def status_of(case: Case) -> str:
    """failed if a run failed, else skipped if a run skipped it, else passed: what the page's filter shows"""
    statuses = {status for status, _ in case.results.values()}
    return next((status for status in ("failed", "skipped") if status in statuses), "passed")


def summary_of(case: Case) -> str:
    """the marks, what the case expects in brackets, its name"""
    outcome = f"[{case.outcome}] " if case.outcome else ""
    return f"{marks(case)} {outcome}{case.name}"


def marks(case: Case) -> str:
    return " ".join(MARKS.get(status, "–") for status, _ in case.results.values())


def problems(case: Case) -> list[str]:
    return [
        f"{run} {status}: {message}"
        for run, (status, message) in case.results.items()
        if status not in ("passed", "") and message
    ]


def table_cell(value: str) -> str:
    return html.escape(value, quote=False).replace("|", "\\|").replace("\n", " ")


def any_skipped(classes: dict[str, list[Case]]) -> bool:
    """whether a case was skipped somewhere: the skipped note is only said then"""
    return any(status_of(case) == "skipped" for cases in classes.values() for case in cases)


def markdown(summary: list[str], classes: dict[str, list[Case]]) -> str:
    legend = f"Each case's result on the {' and the '.join(runs_of(classes))}, in that order: ✅ passed ❌ failed ⏭️ skipped."
    note = [f"> {SKIPPED_NOTE}", ""] if any_skipped(classes) else []
    lines = ["# odk_cli test cases", "", legend, "", *note] + [f"- {line}" for line in summary]
    suite = None
    for klass, cases in classes.items():
        if suite != (klass in COMPATIBILITY):
            suite = klass in COMPATIBILITY
            lines += ["", f"## {SUITES[suite][0]}", "", SUITES[suite][1]]
        lines += ["", f"### {klass}", ""]
        if klass in CLASSES:
            lines += [CLASSES[klass], ""]
        for case in cases:
            if not case.blocks:
                lines.append(f"- {marks(case)} {case.name}")
                continue
            lines += ["<details>", f"<summary>{html.escape(summary_of(case), quote=False)}</summary>", ""]
            for problem in problems(case):
                lines += ["> " + problem.replace("\n", "\n> "), ""]
            for block in case.blocks:
                fence = "````" if "```" in block.text else "```"
                body = [f"{fence}{block.language}", block.text, fence] if block.language else [block.text]
                if block.tables:
                    lines += [f"**{block.title}**", ""]
                    for title, headers, rows in block.tables:
                        lines += [f"*{title}*", "", "| " + " | ".join(headers) + " |", "|" + "---|" * len(headers)]
                        lines += ["| " + " | ".join(table_cell(value) for value in row) + " |" for row in rows] + [""]
                    lines += ["<details>", "<summary>XForm XML</summary>", "", *body, "", "</details>", ""]
                elif block.collapsed:
                    lines += ["<details>", f"<summary>{html.escape(block.title)}</summary>", "", *body, "", "</details>", ""]
                else:
                    lines += [f"**{block.title}**", "", *body, ""]
            lines += ["</details>", ""]
    return "\n".join(lines) + "\n"


# a failure's message in the summary: the first characters, enough to tell what broke (the full one is in cases.html)
SUMMARY_MESSAGE = 1500


def counts(cases: list[Case], run: str) -> str:
    """`✅ 40 ⏭️ 2` for a run, – when it didn't run the cases"""
    statuses = [case.results[run][0] for case in cases]
    found = [f"{MARKS[status]} {statuses.count(status)}" for status in MARKS if statuses.count(status)]
    return " ".join(found) or "–"


def duration(seconds: float) -> str:
    return f"{seconds * 1000:.0f} ms" if seconds < 1 else f"{seconds:.1f} s"


def ran_everywhere(case: Case) -> bool:
    return all(status in ("passed", "failed") for status, _ in case.results.values())


def class_cell(cases: list[Case], run: str) -> str:
    """`✅ 40 ⏭️ 2 · 387 ms`, – when the run didn't run the class"""
    ran, seconds = timing(cases, run)
    return f"{counts(cases, run)} · {duration(seconds)}" if ran else counts(cases, run)


def timing(cases: list[Case], run: str) -> tuple[int, float]:
    """the cases the run ran (passed or failed: a skipped one takes no time), and their time"""
    ran = [case.seconds[run] for case in cases if case.results[run][0] in ("passed", "failed")]
    return len(ran), sum(ran)


# the totals' time rows, from (cases ran, their seconds)
TIMINGS = {
    "⏱️ time": lambda ran, seconds: duration(seconds),
    "cases / s": lambda ran, seconds: f"{ran / seconds:.0f}" if seconds else "–",
    "mean per case": lambda ran, seconds: duration(seconds / ran) if ran else "–",
}
# the slowest cases listed in the summary
SLOWEST = 10


def slowest(every: list[Case], runs: list[str]) -> list[str]:
    """the cases taking the longest on a run, their time on each"""
    found = sorted(every, key=lambda case: max(case.seconds.values()), reverse=True)[:SLOWEST]
    lines = ["", "<details>", f"<summary>The {len(found)} slowest cases</summary>", ""]
    lines += ["| case | " + " | ".join(runs) + " |", "|---|" + "---:|" * len(runs)]
    lines += [
        f"| {table_cell(f'{case.klass} › {case.name}')} | " + " | ".join(duration(case.seconds[run]) for run in runs) + " |"
        for case in found
    ]
    return lines + ["", "</details>"]


def step_summary(classes: dict[str, list[Case]]) -> str:
    """the counts per run and per class side by side, then the cases not passing everywhere, failures first"""
    runs = runs_of(classes)
    every = [case for cases in classes.values() for case in cases]
    lines = ["## odk_cli test cases: " + " vs ".join(runs), ""]
    lines += ["| | " + " | ".join(runs) + " |", "|---|" + "---:|" * len(runs)]
    for status, mark in MARKS.items():
        totals = [str(sum(case.results[run][0] == status for case in every)) for run in runs]
        lines.append(f"| {mark} {status} | " + " | ".join(totals) + " |")
    for label, value in TIMINGS.items():
        lines.append(f"| {label} | " + " | ".join(value(*timing(every, run)) for run in runs) + " |")
    if len(runs) > 1:  # the runs don't run the same cases: their time on the ones they share, to compare
        common = [case for case in every if ran_everywhere(case)]
        times = [duration(timing(common, run)[1]) for run in runs]
        lines.append(f"| ⏱️ the {len(common)} cases both ran | " + " | ".join(times) + " |")
    lines += ["", "Time: each case's own, as JUnit measures it (not the build, the JVM's start or a class's setup)."]
    lines += ["", "| class | " + " | ".join(runs) + " |", "|---|" + "---|" * len(runs)]
    lines += [
        f"| {klass} | " + " | ".join(class_cell(cases, run) for run in runs) + " |"
        for klass, cases in classes.items()
    ]
    lines += slowest(every, runs)
    for status, title in (("failed", "Failed"), ("skipped", "Skipped: known bugs")):
        found = [case for case in every if status_of(case) == status]
        if not found:
            continue
        lines += ["", f"### {title} ({len(found)})", "", f"Marks: {', '.join(runs)}.", ""]
        for case in found:
            label = html.escape(f"{marks(case)} {case.klass} › {case.name}", quote=False)
            lines += ["<details>", f"<summary>{label}</summary>", ""]
            for problem in problems(case):
                cut = problem if len(problem) <= SUMMARY_MESSAGE else problem[:SUMMARY_MESSAGE] + " …"
                lines += ["````", cut, "````", ""]
            lines += ["</details>"]
    run = [os.environ.get(name) for name in ("GITHUB_SERVER_URL", "GITHUB_REPOSITORY", "GITHUB_RUN_ID")]
    if all(run):
        server, repository, run_id = run
        artifacts = f"{server}/{repository}/actions/runs/{run_id}#artifacts"
        lines += ["", f"Every case with its form, answers and expected result: `cases.html` in the [run's artifacts]({artifacts})."]
    return "\n".join(lines) + "\n"


XML_SCRIPT = """<script>
document.addEventListener("toggle", event => {
  const details = event.target;
  if (details.open && details.dataset.xml && details.children.length === 1)
    details.append(document.getElementById("xml-" + details.dataset.xml).content.cloneNode(true));
}, true);
</script>"""

FILTER_SCRIPT = """<script>
function show(filter) {
  document.querySelectorAll(".case").forEach((c) => (c.hidden = filter !== "all" && c.dataset.status !== filter));
  document.querySelectorAll("section").forEach((s) => (s.hidden = !s.querySelector(".case:not([hidden])")));
  document.querySelectorAll("button[data-filter]").forEach((b) => b.classList.toggle("on", b.dataset.filter === filter));
}
document.querySelectorAll("button[data-filter]").forEach((b) => b.addEventListener("click", () => show(b.dataset.filter)));
show("all");
</script>"""


def page(summary: list[str], classes: dict[str, list[Case]]) -> str:
    def code(text: str) -> str:
        return re.sub(r"`([^`]+)`", r"<code>\1</code>", html.escape(text))

    legend = f"Each case's result on the {' and the '.join(runs_of(classes))}, in that order: ✅ passed ❌ failed ⏭️ skipped."
    out = [
        "<!DOCTYPE html><meta charset='utf-8'><title>odk_cli test cases</title><style>",
        "body{font:14px system-ui,sans-serif;margin:2em;max-width:70em}summary{cursor:pointer;padding:2px 0}",
        "details details{margin:.5em 0}details>div{margin:0 0 1em 1.5em}h3{font-size:13px;margin:1em 0 .3em}",
        "p.note{background:#fff8c5;border-left:4px solid #d4a72c;padding:6px 10px}",
        "p.filter button{margin-right:.5em;padding:3px 10px;border:1px solid #ccc;border-radius:12px;background:#fff;cursor:pointer}",
        "p.filter button.on{background:#24292f;color:#fff;border-color:#24292f}",
        "h3.class{font-size:1.1em;margin-top:1.5em}b.saved{color:#1a7f37;font-weight:600}b.refused{color:#bc4c00;font-weight:600}",
        "table{border-collapse:collapse;margin-bottom:.5em}td,th{border:1px solid #ddd;padding:2px 6px;text-align:left;font-size:13px}th{background:#f4f4f4}",
        "pre{background:#f6f8fa;padding:8px;overflow:auto;margin:0}.problem{background:#fee;padding:6px;white-space:pre-wrap}",
        f"</style><h1>odk_cli test cases</h1><p>{html.escape(legend)}</p>",
        f"<p class=note>{html.escape(SKIPPED_NOTE)}</p>" if any_skipped(classes) else "",
        "<ul>",
        *(f"<li>{html.escape(line)}</li>" for line in summary),
        "</ul>",
        # the filter: one status at a time, the classes and suites left empty hidden
        "<p class=filter>Show: " + "".join(
            f"<button data-filter='{key}'>{label} ({count})</button>"
            for key, label, count in [("all", "all", sum(len(cases) for cases in classes.values()))] + [
                (status, f"{MARKS[status]} {status}",
                 sum(status_of(case) == status for cases in classes.values() for case in cases))
                for status in MARKS
            ]
        ) + "</p>",
    ]
    forms: dict[str, int] = {}  # a form's XML (as HTML) → its template's number
    suite = None
    for klass, cases in classes.items():
        if suite != (klass in COMPATIBILITY):
            if suite is not None:
                out.append("</section>")  # the suite before
            suite = klass in COMPATIBILITY
            out.append(f"<section class=suite><h2>{html.escape(SUITES[suite][0])}</h2><p>{code(SUITES[suite][1])}</p>")
        out.append(f"<section class=klass><h3 class=class>{html.escape(klass)}</h3>")
        if klass in CLASSES:
            out.append(f"<p>{code(CLASSES[klass])}</p>")
        for case in cases:
            outcome = f"<b class={'refused' if 'refused' in case.outcome or 'error' in case.outcome else 'saved'}>{html.escape(case.outcome)}</b> " if case.outcome else ""
            title = f"{marks(case)} {outcome}{html.escape(case.name)}"
            if not case.blocks:
                out.append(f"<div class=case data-status={status_of(case)}>{title}</div>")
                continue
            out.append(f"<details class=case data-status={status_of(case)}><summary>{title}</summary><div>")
            out += [f"<p class=problem>{html.escape(problem)}</p>" for problem in problems(case)]
            for block in case.blocks:
                body = f"<pre>{html.escape(block.text)}</pre>" if block.language else f"<p>{code(block.text)}</p>"
                if block.tables:
                    out.append(f"<h3>{code(block.title)}</h3>")
                    for title, headers, rows in block.tables:
                        out.append(f"<p><i>{title}</i></p><table><tr>" + "".join(f"<th>{html.escape(h)}</th>" for h in headers) + "</tr>")
                        out += ["<tr>" + "".join(f"<td>{html.escape(v)}</td>" for v in row) + "</tr>" for row in rows]
                        out.append("</table>")
                    # each form's XML once, at the end: copied in when opened (keeps the page under the gist 1 MB)
                    number = forms.setdefault(body, len(forms))
                    out.append(f"<details class=xml data-xml={number}><summary>XForm XML</summary></details>")
                elif block.collapsed:
                    out.append(f"<details><summary>{code(block.title)}</summary>{body}</details>")
                else:
                    out.append(f"<h3>{code(block.title)}</h3>{body}")
            out.append("</div></details>")
        out.append("</section>")
    out.append("</section>")  # the last suite
    out += [f"<template id=xml-{number}>{body}</template>" for body, number in forms.items()]
    out.append(XML_SCRIPT)
    out.append(FILTER_SCRIPT)
    return "\n".join(out) + "\n"


def main() -> None:
    parser = argparse.ArgumentParser(description="The test cases as a document: build/reports/tests/cases.{md,html}.")
    parser.add_argument("--summary", type=pathlib.Path, help="also append a short version to this file")
    arguments = parser.parse_args()
    summary, classes = collect()
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text(markdown(summary, classes))
    TARGET.with_suffix(".html").write_text(page(summary, classes))
    print(TARGET, TARGET.with_suffix(".html"), sep="\n")
    if arguments.summary:
        with arguments.summary.open("a") as file:
            file.write(step_summary(classes))
        print(arguments.summary)


if __name__ == "__main__":
    main()
