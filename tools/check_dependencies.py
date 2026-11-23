#!/usr/bin/env python3
"""Module-dependency check.

1. Maps every fully defined type in D1-D8 to its module (from its enclosing "com.musecafe.<module>" package).
2. Derives business-module edges from relationship lines between types of different business modules.
3. Parses the business edges declared in D0 (pkg_x -[#1F4E79...]-> pkg_y).
4. Reports edges present in the class diagrams but missing from D0, and D0 edges with no supporting relationship.
5. Checks that both graphs are acyclic.

Usage: python3 -I check_dependencies.py <dir>
"""
import re
import sys
from pathlib import Path

BUSINESS = {"account", "menu", "order", "payment", "inventory", "workspace", "event", "loyalty", "employee", "reporting"}
DECL = re.compile(r'^\s*(?:abstract\s+class|abstract|class|interface|enum)\s+(?:"(?P<q>[^"]+)"|(?P<n>[A-Za-z_][\w.]*))'
                  r'(?:<(?!<)[^>]*>)?(?:\s+as\s+(?P<a>[A-Za-z_]\w*))?(?P<rest>.*)$')
PKG = re.compile(r'^\s*package\s+"(?P<name>[^"]+)"')
REL = re.compile(r'^\s*(?P<a>[A-Za-z_]\w*)\s*(?:"[^"]*"\s*)?(?P<arrow>\S*(?:--|\.\.)\S*)\s*(?:"[^"]*"\s*)?(?P<b>[A-Za-z_]\w*)\s*(?::.*)?$')
COLLAPSED = re.compile(r'<<\s*(ref|D\d|external)\s*>>')


def scan(path):
    module_of, rels = {}, []
    stack, in_block = [], None
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        low = line.lower()
        if in_block:
            if (in_block == "note" and low.startswith("end note")) or (in_block == "legend" and low.startswith("endlegend")):
                in_block = None
            continue
        if low.startswith("note ") and not re.search(r'\bnote\b[^:]*:\s*\S', line):
            in_block = "note"; continue
        if low.startswith("legend"):
            in_block = "legend"; continue
        m = PKG.match(raw)
        if m and line.endswith("{"):
            stack.append(("pkg", m.group("name"))); continue
        d = DECL.match(raw)
        if d:
            ident = d.group("a") or re.sub(r'<.*$', '', d.group("q") or d.group("n"))
            if not COLLAPSED.search(d.group("rest") or ""):
                root = next((n for k, n in reversed(stack) if k == "pkg" and n.startswith("com.musecafe.")), "")
                parts = root.split(".")
                module_of[ident] = parts[2] if len(parts) > 2 else "?"
            if line.endswith("{"):
                stack.append(("cls", ident))
            continue
        if line == "}":
            if stack:
                stack.pop()
            continue
        r = REL.match(raw)
        if r and not r.group("a").startswith("P_") and "hidden" not in r.group("arrow"):
            rels.append((r.group("a"), r.group("b")))
    return module_of, rels


def cycles(edges):
    graph = {}
    for a, b in edges:
        graph.setdefault(a, set()).add(b)
    seen, stack, found = set(), [], []
    def visit(n, path):
        if n in path:
            found.append(path[path.index(n):] + [n]); return
        if n in seen:
            return
        seen.add(n)
        for m in graph.get(n, ()):
            visit(m, path + [n])
    for n in list(graph):
        visit(n, [])
    return found


def main():
    folder = Path(sys.argv[1])
    module_of, rels = {}, []
    for f in sorted(folder.glob("D[1-8].puml")):
        mo, rl = scan(f)
        module_of.update(mo)
        rels += [(a, b, f.stem) for a, b in rl]
    derived = {}
    for a, b, src in rels:
        ma, mb = module_of.get(a), module_of.get(b)
        if ma in BUSINESS and mb in BUSINESS and ma != mb:
            derived.setdefault((ma, mb), set()).add(f"{src}:{a}->{b}")
    d0 = set()
    d0_text = (folder / "D0.puml").read_text(encoding="utf-8")
    for a, b in re.findall(r'^\s*pkg_(\w+)\s+-\[#1F4E79[^\]]*\]->\s*pkg_(\w+)', d0_text, re.M):
        d0.add((a, b))
    errors = []
    for e in sorted(set(derived) - d0):
        errors.append(f"edge {e[0]} -> {e[1]} used in class diagrams but missing from D0 ({sorted(derived[e])[0]})")
    for e in sorted(d0 - set(derived)):
        errors.append(f"D0 edge {e[0]} -> {e[1]} has no supporting relationship in D1-D8")
    for name, g in (("D0", d0), ("derived", set(derived))):
        for c in cycles(g):
            errors.append(f"CYCLE in {name} graph: {' -> '.join(c)}")
    print("Module dependency check")
    print(f"types mapped to modules: {len(module_of)}")
    print(f"D0 business edges: {len(d0)}; edges derived from class diagrams: {len(derived)}")
    for e in sorted(derived):
        print(f"  {e[0]:>10} -> {e[1]:<10} ({len(derived[e])} relationship(s))")
    for e in errors:
        print("ERROR", e)
    print("RESULT:", "PASS" if not errors else f"FAIL ({len(errors)} errors)")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
