"""Hisab runs on Android 8 (API 26) and later. Android's own check (lint) only
looks at the app module; this one reads the compiled ledger rules
(core/build/classes) and names every call to something older phones don't have,
like BigInteger.TWO (Android 13): on a newer computer all of them exist.

    python3 -I tools/check-core-apis.py <Android SDK> core/build/classes/kotlin/main
"""

import struct
import sys
import xml.etree.ElementTree as ElementTree
from pathlib import Path

OLDEST = 26


def references(data: bytes):
    """Every (class, member name, member type) a class file refers to."""
    count = struct.unpack_from(">H", data, 8)[0]
    at, index, pool = 10, 1, {}
    while index < count:
        tag = data[at]
        if tag == 1:
            length = struct.unpack_from(">H", data, at + 1)[0]
            pool[index] = data[at + 3 : at + 3 + length].decode("utf-8", "replace")
            at += 3 + length
        elif tag in (7, 8, 16, 19, 20):
            pool[index] = (tag, struct.unpack_from(">H", data, at + 1)[0])
            at += 3
        elif tag in (9, 10, 11, 12, 17, 18):
            pool[index] = (tag, *struct.unpack_from(">HH", data, at + 1))
            at += 5
        elif tag in (3, 4):
            at += 5
        elif tag in (5, 6):
            at += 9
            index += 1
        elif tag == 15:
            at += 4
        else:
            raise ValueError(f"unknown constant {tag}")
        index += 1
    for entry in pool.values():
        if isinstance(entry, tuple) and entry[0] in (9, 10, 11):
            _, owner, member = entry
            _, name, kind = pool[member]
            yield pool[pool[owner][1]], pool[name], pool[kind]
        elif isinstance(entry, tuple) and entry[0] == 7:
            yield pool[entry[1]], None, None


def main(sdk: str, classes: str) -> int:
    versions = sorted(Path(sdk).glob("platforms/android-*/data/api-versions.xml"), key=lambda p: [int(x) for x in p.parts[-3].split("-")[1].split(".") if x.isdigit()])
    api = {}
    for node in ElementTree.parse(versions[-1]).getroot().iter("class"):
        since = float(node.get("since", 1))
        members = {child.get("name"): float(child.get("since", since)) for child in node if child.tag in ("method", "field")}
        parents = [(child.get("name"), float(child.get("since", since))) for child in node if child.tag in ("extends", "implements")]
        api[node.get("name")] = (since, members, parents)

    def member_since(owner: str, key: str):
        """The oldest version in which `owner` has the member, itself or inherited; None: Android doesn't list it."""
        if owner not in api:
            return None
        since, members, parents = api[owner]
        found = [members[key]] if key in members else []
        found += [max(at, inherited) for parent, at in parents if (inherited := member_since(parent, key)) is not None]
        return max(since, min(found)) if found else None

    seen, problems = set(), []
    for file in sorted(Path(classes).rglob("*.class")):
        for owner, name, kind in references(file.read_bytes()):
            owner = owner.lstrip("[")
            owner = owner[1:-1] if owner.startswith("L") and owner.endswith(";") else owner
            if not owner.startswith(("java/", "javax/")) or (owner, name, kind) in seen:
                continue
            seen.add((owner, name, kind))
            if name is None:
                since = api[owner][0] if owner in api else None
            else:
                since = member_since(owner, name + kind if kind.startswith("(") else name)
            what = owner.replace("/", ".") + (f".{name}" if name else "")
            if since is None and (name is None or not name.startswith("<")) and owner != "java/lang/invoke/LambdaMetafactory" and owner != "java/lang/invoke/StringConcatFactory":
                problems.append(f"{what}{kind or ''}: not on Android at all ({file.name})")
            elif since is not None and since > OLDEST:
                problems.append(f"{what}: only since API {since:g} ({file.name})")
    print(f"{len(seen)} uses of the Java library checked against Android {OLDEST}.")
    for problem in problems:
        print("  " + problem)
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:]))
