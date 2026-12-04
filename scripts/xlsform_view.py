"""An XForm read back as XLSForm-like `survey` and `choices` sheets, for reading test forms: close to what pyxform
would have been given, not its exact source (a calculate without a body control could have been a `hidden`, labels
are the default language's, the `meta` group is left out).

    survey, choices = xlsform(xml_text)   # each: (headers, rows), only the columns that have a value
"""

import re
import xml.etree.ElementTree as ElementTree

XF = "{http://www.w3.org/2002/xforms}"
JR = "{http://openrosa.org/javarosa}"
H = "{http://www.w3.org/1999/xhtml}"
ODK = "{http://www.opendatakit.org/xforms}"

TYPES = {
    "string": "text", "int": "integer", "decimal": "decimal", "date": "date", "time": "time",
    "dateTime": "datetime", "geopoint": "geopoint", "geotrace": "geotrace", "geoshape": "geoshape",
    "barcode": "barcode", "boolean": "acknowledge",
}
PRELOADS = {("timestamp", "start"): "start", ("timestamp", "end"): "end", ("date", "today"): "today",
            ("property", "deviceid"): "deviceid", ("property", "username"): "username"}
UPLOADS = {"image": "image", "audio": "audio", "video": "video"}
SURVEY_COLUMNS = [
    "type", "name", "label", "hint", "required", "relevant", "constraint", "constraint_message", "calculation",
    "default", "on load", "readonly", "repeat_count", "appearance", "choice_filter",
]


def local(tag: str) -> str:
    return tag.rsplit("}", 1)[-1]


def text(element) -> str:
    return " ".join("".join(element.itertext()).split()) if element is not None else ""


def xlsform(xml_text: str) -> tuple[tuple[list[str], list[list[str]]], tuple[list[str], list[list[str]]]]:
    root = ElementTree.fromstring(xml_text)
    head, body = root.find(f"{H}head"), root.find(f"{H}body")
    model = head.find(f"{XF}model")

    # the default language's itext: id -> text
    itext = {}
    translations = model.findall(f"{XF}itext/{XF}translation")
    translations.sort(key=lambda translation: translation.get("default") is None)
    for translation in reversed(translations):  # the default one last, so that it wins
        for entry in translation.findall(f"{XF}text"):
            values = entry.findall(f"{XF}value")
            plain = [value for value in values if value.get("form") is None] or values
            itext[entry.get("id")] = text(plain[0]) if plain else ""

    def label_of(element) -> str:
        if element is None:
            return ""
        reference = re.match(r"jr:itext\('(.+)'\)", element.get("ref") or "")
        return itext.get(reference.group(1), "") if reference else text(element)

    instances = model.findall(f"{XF}instance")
    primary = next(instance for instance in instances if instance.get("id") is None)
    data = next(iter(primary))
    root_path = "/" + local(data.tag)

    def expression(value: str | None) -> str:
        """absolute paths of the form as `${name}`, as written in XLSForm"""
        if not value:
            return ""
        value = " ".join(value.split())
        return re.sub(re.escape(root_path) + r"(/[\w.-]+)+", lambda match: "${" + match.group(0).rsplit("/", 1)[-1] + "}", value)

    binds = {
        bind.get("nodeset"): {local(key): value for key, value in bind.attrib.items()}
        for bind in model.findall(f"{XF}bind")
    }
    setvalues = {}
    for setvalue in root.iter(f"{XF}setvalue"):
        column = "default" if setvalue.get("event") == "odk-instance-first-load" else "on load"
        setvalues.setdefault(setvalue.get("ref"), {})[column] = expression(setvalue.get("value") or text(setvalue))

    # the choice lists: from secondary instances (itemsets), or inline items named after their question
    choices: list[list[str]] = []
    lists_done = set()

    def add_list(name: str, items: list[tuple[str, str]]):
        if name in lists_done:
            return
        lists_done.add(name)
        choices.extend([name, value, label] for value, label in items)

    secondary = {instance.get("id"): instance for instance in instances if instance.get("id")}

    def instance_items(name: str) -> list[tuple[str, str]]:
        items = []
        for item in secondary[name].iter() if name in secondary else []:
            if local(item.tag) != "item":
                continue
            fields = {local(child.tag): text(child) for child in item}
            items.append((fields.get("name", ""), itext.get(fields.get("itextId", ""), "") or fields.get("label", "")))
        return items

    # body controls by their path: groups and repeats too
    controls: dict[str, tuple[object, str]] = {}

    def walk(element, parent: str):
        for child in element:
            kind = local(child.tag)
            ref = child.get("ref") or child.get("nodeset") or ""
            if ref and not ref.startswith("/"):
                ref = f"{parent}/{ref}"
            if kind in ("group", "repeat"):
                if kind == "repeat" and ref == parent and local(element.tag) == "group":
                    # pyxform wraps a repeat in a group of the same ref, which carries the label
                    controls[ref] = (_RepeatWithLabel(child, element.find(f"{XF}label")), "repeat")
                elif kind == "repeat" or (ref and ref not in controls):
                    controls[ref] = (child, kind)
                walk(child, ref or parent)
            elif ref and kind not in ("label", "hint", "setvalue"):
                controls[ref] = (child, kind)

    walk(body, root_path)

    survey: list[dict[str, str]] = []

    def question(path: str, node) -> dict[str, str] | None:
        bind = binds.get(path, {})
        control, kind = controls.get(path, (None, ""))
        name = path.rsplit("/", 1)[-1]
        row = {"name": name}
        if control is not None:
            row["label"] = label_of(control.find(f"{XF}label"))
            row["hint"] = label_of(control.find(f"{XF}hint"))
            row["appearance"] = control.get("appearance", "")
            if kind in ("select1", "select"):
                itemset = control.find(f"{XF}itemset")
                if itemset is not None:
                    nodeset = itemset.get("nodeset", "")
                    list_match = re.match(r"instance\('([^']+)'\)", nodeset)
                    list_name = list_match.group(1) if list_match else name
                    filter_match = re.search(r"\[(.+)\]", nodeset)
                    row["choice_filter"] = expression(filter_match.group(1)) if filter_match else ""
                    add_list(list_name, instance_items(list_name))
                else:
                    list_name = name
                    add_list(list_name, [
                        (text(item.find(f"{XF}value")), label_of(item.find(f"{XF}label")))
                        for item in control.findall(f"{XF}item")
                    ])
                row["type"] = f"{'select_one' if kind == 'select1' else 'select_multiple'} {list_name}"
            elif kind == "upload":
                row["type"] = UPLOADS.get((control.get("mediatype") or "").split("/")[0], "file")
            elif kind == "trigger":
                row["type"] = "acknowledge"
            elif kind == "range":
                row["type"] = "range"
            elif bind.get("readonly") == "true()" and bind.get("type", "string") == "string" and "calculate" not in bind:
                row["type"] = "note"
            else:
                row["type"] = TYPES.get(bind.get("type", "string"), bind.get("type", "text"))
        elif (bind.get("preload"), bind.get("preloadParams")) in PRELOADS:
            row["type"] = PRELOADS[bind.get("preload"), bind.get("preloadParams")]
        elif "calculate" in bind:
            row["type"] = "calculate"
        else:
            row["type"] = "hidden"
        row["required"] = "yes" if bind.get("required") == "true()" else expression(bind.get("required", "false()")).replace("false()", "")
        row["relevant"] = expression(bind.get("relevant"))
        row["constraint"] = expression(bind.get("constraint"))
        row["constraint_message"] = bind.get("constraintMsg", "")
        row["calculation"] = expression(bind.get("calculate"))
        row["readonly"] = "yes" if bind.get("readonly") == "true()" and row["type"] not in ("note", "calculate") and control is not None else ""
        row["default"] = setvalues.get(path, {}).get("default") or (text(node) if len(node) == 0 else "")
        row["on load"] = setvalues.get(path, {}).get("on load", "")
        return row

    def nodes(element, path: str):
        seen = set()
        for child in element:
            name = local(child.tag)
            child_path = f"{path}/{name}"
            if child_path in seen or (path == root_path and name == "meta"):
                continue  # a repeat's template and its first instance; the meta group pyxform adds
            seen.add(child_path)
            control, kind = controls.get(child_path, (None, ""))
            if len(child):  # in an instance, only groups and repeats have children
                begin = "begin_repeat" if kind == "repeat" else "begin_group"
                bind = binds.get(child_path, {})
                label = control.find(f"{XF}label") if control is not None else None
                row = {"type": begin, "name": name, "label": label_of(label), "relevant": expression(bind.get("relevant"))}
                if kind == "repeat" and control is not None:
                    row["repeat_count"] = expression(control.get(f"{JR}count"))
                    row["appearance"] = control.get("appearance", "")
                survey.append(row)
                nodes(child, child_path)
                survey.append({"type": begin.replace("begin", "end"), "name": name})
            else:
                survey.append(question(child_path, child))

    nodes(data, root_path)

    columns = [column for column in SURVEY_COLUMNS if any(row.get(column) for row in survey)]
    survey_rows = [[row.get(column, "") for column in columns] for row in survey]
    return (columns, survey_rows), (["list_name", "name", "label"], choices)


class _RepeatWithLabel:
    """A repeat seen through its enclosing group: the group's label, the repeat's attributes."""

    def __init__(self, repeat, label):
        self.repeat, self.label = repeat, label

    def get(self, key, default=None):
        return self.repeat.get(key, default)

    def find(self, path):
        return self.label if path == f"{XF}label" else self.repeat.find(path)
