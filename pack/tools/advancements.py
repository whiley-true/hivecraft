"""Lists every advancement the pack would have had, for pack/removed_advancements.xlsx.

The mod takes every advancement with something to show out of the game as the server reads them
(mod/.../world/NoAdvancements.java, since mod 2.73.0). This reads the same files the server would: the
game's own jar and every jar in a mods folder (jars inside jars included), and writes what went, by the
tab it was on in the advancements screen.

    python tools/advancements.py <instance>/minecraft/mods <minecraft-client.jar> removed_advancements.xlsx
        [--earned <world>/advancements] [--names <instance>/minecraft/usercache.json]

--earned adds, for each advancement, the players of that world who had earned it and when; --names says
who they are, where the game's own list of the players it has seen knows.
Needs openpyxl. Reads only; the jars are never run.
"""
import argparse
import io
import json
import re
import sys
import zipfile
from pathlib import Path

ADVANCEMENT = re.compile(r"^data/([^/]+)/advancements?/(.+)\.json$")
LANG = re.compile(r"^assets/[^/]+/lang/en_us\.json$")
MOD_ID = re.compile(r'^\s*modId\s*=\s*"([^"]+)"', re.M)
DISPLAY_NAME = re.compile(r'^\s*displayName\s*=\s*"([^"]+)"', re.M)


def read_jar(jar: zipfile.ZipFile, source: str, found: dict, lang: dict, mods: dict) -> None:
    """Takes a jar's advancements, its English and the mods it says it is; and the same of each jar inside it."""
    for name in jar.namelist():
        if name == "META-INF/neoforge.mods.toml":
            text = jar.read(name).decode("utf-8", "replace")
            own = text.split("[[dependencies", 1)[0]  # what follows names the mods it needs, not the ones it is
            names = DISPLAY_NAME.findall(own)
            for at, mod in enumerate(MOD_ID.findall(own)):
                mods.setdefault(mod, names[at] if at < len(names) else mod)
        elif LANG.match(name):
            try:
                for key, value in json.loads(jar.read(name).decode("utf-8-sig", "replace"), strict=False).items():
                    if isinstance(value, str):
                        lang.setdefault(key, value)
            except ValueError:
                pass
        elif name.endswith(".jar"):
            try:
                with zipfile.ZipFile(io.BytesIO(jar.read(name))) as inner:
                    read_jar(inner, source, found, lang, mods)
            except zipfile.BadZipFile:
                pass
        else:
            match = ADVANCEMENT.match(name)
            if match:
                try:
                    one = json.loads(jar.read(name).decode("utf-8-sig", "replace"), strict=False)
                except ValueError:
                    continue
                if isinstance(one, dict):
                    found.setdefault(f"{match.group(1)}:{match.group(2)}", (one, source))


def words(text, lang: dict) -> str:
    """A title or description as a player reads it: a text component, in English."""
    if text is None:
        return ""
    if isinstance(text, str):
        return text
    if isinstance(text, list):
        return "".join(words(part, lang) for part in text)
    if isinstance(text, dict):
        said = ""
        if "translate" in text:
            said = lang.get(text["translate"], text.get("fallback", text["translate"]))
            given = [words(part, lang) for part in text.get("with", [])]
            for at, value in enumerate(given, 1):
                said = said.replace(f"%{at}$s", value)
            for value in given:
                said = said.replace("%s", value, 1)
        elif "text" in text:
            said = str(text["text"])
        return said + "".join(words(part, lang) for part in text.get("extra", []))
    return str(text)


def holds(condition, mods: dict):
    """Whether a NeoForge condition holds in this pack: True, False, or None where this cannot tell."""
    if not isinstance(condition, dict):
        return None
    kind = str(condition.get("type", "")).split(":")[-1]
    if kind == "mod_loaded":
        return condition.get("modid") in mods
    if kind == "not":
        inner = holds(condition.get("value"), mods)
        return None if inner is None else not inner
    if kind in ("and", "or"):
        each = [holds(one, mods) for one in condition.get("values", [])]
        if kind == "and":
            return False if False in each else None if None in each else True
        return True if True in each else None if None in each else False
    if kind in ("true", "always"):
        return True
    if kind in ("false", "never"):
        return False
    return None


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("mods", type=Path)
    parser.add_argument("minecraft", type=Path)
    parser.add_argument("out", type=Path)
    parser.add_argument("--earned", type=Path)
    parser.add_argument("--names", type=Path)
    args = parser.parse_args()
    from openpyxl import Workbook
    from openpyxl.styles import Alignment, Font, PatternFill
    from openpyxl.utils import get_column_letter

    found, lang, mods = {}, {}, {"minecraft": "Minecraft"}
    with zipfile.ZipFile(args.minecraft) as jar:
        read_jar(jar, "Minecraft", found, lang, mods)
    for path in sorted(args.mods.glob("*.jar"), key=lambda one: one.name.lower()):
        try:
            with zipfile.ZipFile(path) as jar:
                read_jar(jar, path.name, found, lang, mods)
        except zipfile.BadZipFile:
            print(f"not a jar: {path.name}", file=sys.stderr)

    earned, names, jars = {}, {}, len(list(args.mods.glob("*.jar")))
    if args.names and args.names.is_file():
        names = {one.get("uuid"): one.get("name") for one in json.loads(args.names.read_text(encoding="utf-8")) if isinstance(one, dict)}
    if args.earned and args.earned.is_dir():
        for file in args.earned.glob("*.json"):
            who = names.get(file.stem) or file.stem
            for key, progress in json.loads(file.read_text(encoding="utf-8")).items():
                if isinstance(progress, dict) and progress.get("done"):
                    when = max(progress.get("criteria", {}).values(), default="")
                    earned.setdefault(key, []).append(f"{who} ({when[:10]})" if when else who)

    def root_of(key: str) -> str:
        seen = set()
        while key in found and key not in seen:
            seen.add(key)
            parent = found[key][0].get("parent")
            if not isinstance(parent, str):
                break
            key = parent if ":" in parent else f"minecraft:{parent}"
        return key

    rows, off, unsure = [], 0, 0
    for key, (one, source) in found.items():
        display = one.get("display")
        if not isinstance(display, dict):
            continue
        conditions = one.get("neoforge:conditions")
        loads = True
        if isinstance(conditions, list) and conditions:
            each = [holds(condition, mods) for condition in conditions]
            loads = False if False in each else None if None in each else True
        if loads is False:  # a mod it waits for is not in the pack: the game never had it
            off += 1
            continue
        unsure += loads is None
        namespace, path = key.split(":", 1)
        root = root_of(key)
        tab = found.get(root, ({}, ""))[0].get("display") if root in found else None
        group = words(tab.get("title"), lang) if isinstance(tab, dict) else "(no tab: its root is not shown)"
        rows.append({
            "Mod": mods.get(namespace, namespace), "Group (tab)": group, "Category": path.rsplit("/", 1)[0] if "/" in path else "",
            "Advancement": words(display.get("title"), lang), "Description": words(display.get("description"), lang),
            "Kind": str(display.get("frame", "task")), "Hidden until earned": "yes" if display.get("hidden") else "",
            "Root of its tab": "yes" if root == key else "", "Id": key, "Parent": one.get("parent", "") if isinstance(one.get("parent"), str) else "",
            "Kept unseen": "yes: it unlocks a recipe" if isinstance(one.get("rewards"), dict) and "recipes" in one["rewards"] else "",
            "From": source, "Loads only if": "a condition this could not read" if loads is None else "",
            "Earned in our world by": ", ".join(sorted(earned.get(key, []))),
        })
    rows.sort(key=lambda row: (row["Mod"] != "Minecraft", row["Mod"].lower(), row["Group (tab)"].lower(), row["Root of its tab"] != "yes", row["Category"], row["Id"]))
    unseen = sum(1 for one, _ in found.values() if not isinstance(one.get("display"), dict))

    book = Workbook()
    head, fill = Font(bold=True, color="FFFFFF"), PatternFill("solid", fgColor="305496")

    def sheet(title: str, columns: list, lines: list, widths: dict):
        page = book.create_sheet(title)
        page.append(columns)
        for line in lines:
            page.append(line)
        for at, column in enumerate(columns, 1):
            cell = page.cell(row=1, column=at)
            cell.font, cell.fill = head, fill
            page.column_dimensions[get_column_letter(at)].width = widths.get(column, 16)
        for row in page.iter_rows(min_row=2):
            for cell in row:
                cell.alignment = Alignment(vertical="top", wrap_text=columns[cell.column - 1] == "Description")
        page.freeze_panes = "A2"
        page.auto_filter.ref = page.dimensions
        return page

    book.remove(book.active)
    columns = list(rows[0]) if rows else []
    if not earned:
        columns.remove("Earned in our world by")
    widths = {"Mod": 24, "Group (tab)": 28, "Category": 18, "Advancement": 36, "Description": 70, "Kind": 11, "Hidden until earned": 12, "Root of its tab": 10,
              "Id": 48, "Parent": 44, "Kept unseen": 22, "From": 44, "Loads only if": 16, "Earned in our world by": 50}
    sheet("Removed advancements", columns, [[row[column] for column in columns] for row in rows], widths)

    groups = {}
    for row in rows:
        one = groups.setdefault((row["Mod"], row["Group (tab)"]), [0, 0, 0, 0])
        one[0] += 1
        one[1] += row["Kind"] == "goal"
        one[2] += row["Kind"] == "challenge"
        one[3] += bool(row["Earned in our world by"])
    sheet("Groups", ["Mod", "Group (tab)", "Advancements", "Goals", "Challenges", "Earned in our world"],
          [[mod, group, *counts] for (mod, group), counts in groups.items()] + [["Total", "", *[sum(counts[at] for counts in groups.values()) for at in range(4)]]],
          {"Mod": 24, "Group (tab)": 32})
    notes = sheet("Notes", ["What", "How many"], [
        ["Advancements removed: every one with something to show (a title, a toast, a place on the advancements screen)", len(rows)],
        ["Tabs (groups) they were on", len(groups)],
        ["Of those, kept with nothing to show, since they unlock a recipe in the recipe book (\"Kept unseen\")", sum(1 for row in rows if row["Kept unseen"])],
        ["What an advancement gave is gone with it: Corail Tombstone's gave loot, Repurposed Structures' gave experience", ""],
        ["Unseen advancements kept: they unlock recipes in the recipe book, or let a mod notice something. No player is shown them", unseen],
        ["Not counted: advancements that wait for a mod the pack does not have, so the game never had them", off],
        ["Counted, but with a condition this could not read: the game may never have had them", unsure],
        ["Read from", f"the game's own jar and the {jars} jars of the pack's mods folder"],
        ["Removed by", "the wT: HiveCraft mod, 2.73.0 on (world/NoAdvancements, mixin/NoAdvancementsMixin)"],
        ["Made by", "pack/tools/advancements.py"],
    ], {"What": 110, "How many": 60})
    for row in notes.iter_rows(min_row=2, max_col=2):
        row[1].alignment = Alignment(horizontal="left", vertical="top")
    book.save(args.out)
    print(f"{len(rows)} removed advancements on {len(groups)} tabs, {unseen} unseen kept, {off} never loaded, {unsure} unsure -> {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
