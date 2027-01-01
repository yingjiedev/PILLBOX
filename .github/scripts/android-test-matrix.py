#!/usr/bin/env python3
"""Select isolated instrumentation groups; fail a full run if a test is unassigned."""
import json
import os
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
CONFIG = json.loads((Path(__file__).with_name("android-test-matrix.json")).read_text())
full = os.environ.get("FULL_REGRESSION", "false").lower() == "true"
groups = CONFIG["regular"] + (CONFIG["additional"] if full else [])

# Ensure the full matrix covers every checked-in Kotlin @Test declaration, including
# method-specific selectors in the health screenshot groups. Normal PRs keep their
# short baseline; new full-regression classes must be explicitly grouped.
inventory = {}
for root in (ROOT / "app/src/androidTest", ROOT / "core/data/src/androidTest"):
    for path in sorted(root.rglob("*.kt")):
        source = path.read_text()
        if not re.search(r"@Test\b", source):
            continue
        package = re.search(r"^package\s+(\S+)", source, re.M).group(1)
        methods = re.findall(r"@Test\b[\s\S]*?\bfun\s+([^\s(]+)\s*\(", source)
        if len(methods) != len(re.findall(r"@Test\b", source)):
            raise ValueError(f"Cannot enumerate test methods: {path}")
        name = f"{package}.{path.stem}"
        if name in inventory or len(set(methods)) != len(methods):
            raise ValueError(f"Duplicate test declaration: {path}")
        inventory[name] = set(methods)

selected = set()
executions = 0
seen_groups = set()
for group in groups:
    if group["group"] in seen_groups:
        raise ValueError(f"Duplicate group: {group['group']}")
    seen_groups.add(group["group"])
    tests = []
    for selector in group["classes"].split(","):
        name, _, method = selector.partition("#")
        available = inventory.get(name)
        if not available or (method and method not in available):
            raise ValueError(f"Unknown instrumentation selector: {selector}")
        tests.extend((name, m) for m in ([method] if method else sorted(available)))
    if len(tests) < group["expected"] or len(tests) != len(set(tests)):
        raise ValueError(f"Unexpected group coverage: {group['group']} {len(tests)}")
    selected.update(tests)
    executions += len(tests)
    print(f"{group['group']}: {len(tests)} selected")
    # Pin the actual current count rather than allow a run with a truncated test list.
    group["expected"] = len(tests)

if full:
    missing = {(name, m) for name, methods in inventory.items() for m in methods} - selected
    if missing:
        raise ValueError(f"Full regression missing {sorted(missing)}")

print(f"{len(selected)} distinct tests; {executions} normal executions; full={full}")
matrix = json.dumps({"include": groups}, separators=(",", ":"))
output = os.environ.get("GITHUB_OUTPUT")
if output:
    with open(output, "a", encoding="utf-8") as f:
        f.write(f"matrix={matrix}\nfull={'true' if full else 'false'}\n")
