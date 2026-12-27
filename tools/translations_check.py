#!/usr/bin/env python3
"""The app's texts in every language it ships: python3 -I tools/translations_check.py

The base is English, app/src/main/res/values/strings.xml. Each app/src/main/res/values-<language>/strings.xml must
  - have every text of the base (a text marked translatable="false" and the names in NAMES are the same everywhere),
  - have no text the base doesn't,
  - keep each text's placeholders (%1$s, %2$d…), which the app fills with a name or a number.
app/src/main/assets/labels.json (the unit's own short texts, in full: "en" and one section per translation) must be
objects of text → non-empty text, and each translation must have a text for every page, setting and value of the Global
Settings (app/src/main/assets/settings.json and settings-stock.json, and the Global EQ's in Settings.kt), the ones that stay as the unit prints
them too ("USB": "USB"): that a name stays is then somebody's choice, not something forgotten. Only a text with no word
in it ("12", "0.5 s", a jack's size) needs none. Prints every problem and exits 1 if there is any.
"""
import json
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
OWN = ROOT / "desktop/src/main/texts"
LABELS = ROOT / "app/src/main/assets/labels.json"
SETTINGS = ROOT / "app/src/main/assets/settings.json"
SETTINGS_STOCK = ROOT / "app/src/main/assets/settings-stock.json"   # Line 6's own menu: a setting HXtra replaces is only here
SETTINGS_KT = ROOT / "shared/src/main/kotlin/br/app/hxpad/Settings.kt"
NAMES = {"app_name"}   # a name is not translated: a translation may leave it out
PLACEHOLDER = re.compile(r"%(?:\d+\$)?[sd]")
WORDLESS = re.compile(r"""[\d\s.,/+\-"]*(?: s)?""")   # a number, with the seconds' "s" at most: the same in every language
KT_DEF = re.compile(r'''Def\(\d+, ("(?:[^"\\]|\\.)*"), ("(?:[^"\\]|\\.)*"), [^\n]*''')
KT_OPTION = re.compile(r'''to ("(?:[^"\\]|\\.)*")''')


def texts(xml):
    """name → (text, translatable) of a strings.xml. A plural's text is all its forms together."""
    out = {}
    for node in ET.fromstring(xml):
        if node.tag in ("string", "plurals", "string-array"):
            out[node.get("name")] = ("".join(node.itertext()), node.get("translatable") != "false")
    return out


def placeholders_differ(base_text, other_text):
    """True when the two texts ask the app for different things. A language may have more or fewer plural forms than
    English, so only which placeholders appear is compared, not how many times."""
    return set(PLACEHOLDER.findall(base_text)) != set(PLACEHOLDER.findall(other_text))


def strings_problems(base, other):
    """What is wrong with a translation [other] of [base], both as texts() gives them."""
    problems = []
    wanted = {name for name, (_, translatable) in base.items() if translatable and name not in NAMES}
    missing = sorted(wanted - other.keys())
    if missing:
        problems.append(f"{len(missing)} not translated: {', '.join(missing[:10])}{'…' if len(missing) > 10 else ''}")
    extra = sorted(other.keys() - base.keys())
    if extra:
        problems.append(f"not in the base: {', '.join(extra[:10])}{'…' if len(extra) > 10 else ''}")
    for name in sorted(other.keys() & base.keys()):
        if placeholders_differ(base[name][0], other[name][0]):
            problems.append(f"{name}: placeholders differ from the base's")
    return problems


def labels_problems(data):
    problems = []
    if not isinstance(data, dict) or "en" not in data:
        return ['labels.json needs an "en" section']
    for language, section in data.items():
        if not isinstance(section, dict):
            problems.append(f"labels.json, {language}: not an object")
            continue
        bad = sorted(k for k, v in section.items() if not isinstance(v, str) or not v.strip())
        if bad:
            problems.append(f"labels.json, {language}: empty or not a text: {', '.join(bad[:10])}")
    return problems


def settings_texts(catalog, kotlin=""):
    """Every text of the Global Settings a reader sees, in the order met: the pages', the settings' and their values' names,
    of the catalog (settings.json, as json.loads gives it) and of the settings written in Settings.kt (the Global EQ)."""
    out = []

    def add(text):
        if text and text not in out:
            out.append(text)
    for setting in catalog:
        add(setting.get("page", ""))
        add(setting.get("name", ""))
        for option in setting.get("options") or []:
            add(str(option.get("label", "")))
    for line in KT_DEF.finditer(kotlin):
        for text in (line.group(1), line.group(2), *KT_OPTION.findall(line.group(0))):
            add(json.loads(text))
    return out


def settings_problems(texts, labels):
    """The settings' texts a translation of labels.json has nothing for."""
    problems = []
    for language, section in labels.items():
        if language == "en" or not isinstance(section, dict):
            continue
        missing = [t for t in texts if t not in section and not WORDLESS.fullmatch(t)]
        if missing:
            problems.append(f"labels.json, {language}: {len(missing)} of the settings' texts not translated: {', '.join(missing[:10])}{'…' if len(missing) > 10 else ''}")
    return problems


def main():
    problems = []
    base = texts((RES / "values/strings.xml").read_text(encoding="utf-8"))
    languages = sorted(p for p in RES.glob("values-*/strings.xml"))
    for path in languages:
        folder = path.parent.name
        problems += [f"{folder}: {p}" for p in strings_problems(base, texts(path.read_text(encoding="utf-8")))]
    own = texts((OWN / "values/strings.xml").read_text(encoding="utf-8"))        # what a computer says in another way
    problems += [f"desktop: {name} is not a text of the app" for name in own if name not in base]
    for path in sorted(OWN.glob("values-*/strings.xml")):
        problems += [f"desktop, {path.parent.name}: {p}" for p in strings_problems(own, texts(path.read_text(encoding="utf-8")))]
    labels = json.loads(LABELS.read_text(encoding="utf-8"))
    problems += labels_problems(labels)
    catalog = json.loads(SETTINGS.read_text(encoding="utf-8")) + json.loads(SETTINGS_STOCK.read_text(encoding="utf-8"))
    settings = settings_texts(catalog, SETTINGS_KT.read_text(encoding="utf-8"))
    if isinstance(labels, dict):
        problems += settings_problems(settings, labels)
    for p in problems:
        print(p)
    if problems:
        sys.exit(1)
    print(f"{len(base)} texts and {len(settings)} of the settings, {len(languages)} translation(s) complete")


if __name__ == "__main__":
    main()
