#!/usr/bin/env python3
"""UML-to-Java conformance check.

Compares compiled classes (via `javap -p`) with the fully defined types in D1-D8.puml:
  * type kind (class / abstract class / interface / enum) and final modifier
  * superclass and implemented / extended interfaces (from UML generalization and realization lines)
  * every attribute, constructor and method: name, parameter types, return type, visibility,
    static / final / abstract modifiers, enum constants
Non-private Java members absent from the UML are errors. Extra private members are reported
as INFO (implementation helpers that are not part of the public contract).

Usage: python3 -I check_java_vs_uml.py <uml-dir> <classes-dir>
"""
import re
import subprocess
import sys
from pathlib import Path

DECL = re.compile(r'^\s*(?P<kind>abstract\s+class|class|interface|enum)\s+(?:"(?P<q>[^"]+)"|(?P<n>[A-Za-z_]\w*))'
                  r'(?:<(?!<)[^>]*>)?(?:\s+as\s+(?P<a>[A-Za-z_]\w*))?(?P<rest>.*)$')
COLLAPSED = re.compile(r'<<\s*(ref|D\d|external)\s*>>')
GEN = re.compile(r'^\s*(\w+)\s+-\w*-\|>\s*(\w+)')
REAL = re.compile(r'^\s*(\w+)\s+\.\w*\.\|>\s*(\w+)')
VIS_WORD = {"public": "+", "private": "-", "protected": "#"}


def norm(t):
    t = re.sub(r'\b(?:[a-z_]\w*\.)+(?=[A-Z])', '', t.strip())
    return re.sub(r'\s+', '', t)


def split_params(s):
    out, depth, cur = [], 0, ""
    for ch in s:
        if ch == '<':
            depth += 1
        elif ch == '>':
            depth -= 1
        if ch == ',' and depth == 0:
            out.append(cur); cur = ""
        else:
            cur += ch
    if cur.strip():
        out.append(cur)
    return [p.strip() for p in out]


def parse_uml(folder):
    types, gens, reals = {}, [], []
    for f in sorted(folder.glob("D[1-8].puml")):
        current, in_note = None, False
        for raw in f.read_text(encoding="utf-8").splitlines():
            line = raw.strip()
            low = line.lower()
            if in_note:
                if low.startswith("end note") or low.startswith("endlegend"):
                    in_note = False
                continue
            if (low.startswith("note ") and not re.search(r'\bnote\b[^:]*:\s*\S', line)) or low.startswith("legend"):
                in_note = True
                continue
            if current:
                if line == "}":
                    current = None
                    continue
                if line and line != "--":
                    types[current]["members"].append(line)
                continue
            m = DECL.match(raw)
            if m:
                ident = m.group("a") or re.sub(r'<.*$', '', m.group("q") or m.group("n"))
                if COLLAPSED.search(m.group("rest") or ""):
                    continue
                types[ident] = {"kind": re.sub(r'\s+', ' ', m.group("kind")), "final": "<<final>>" in (m.group("rest") or ""),
                                "members": [], "diagram": f.stem}
                if line.endswith("{"):
                    current = ident
                continue
            g = GEN.match(raw)
            if g:
                gens.append((g.group(1), g.group(2)))
            r = REAL.match(raw)
            if r:
                reals.append((r.group(1), r.group(2)))
    return types, gens, reals


def uml_members(type_name, info):
    members = {}
    for line in info["members"]:
        if info["kind"] == "enum" and re.fullmatch(r'[A-Z_][A-Z0-9_]*', line):
            members[("literal", line, ())] = {}
            continue
        mods = set(re.findall(r'\{(\w+)\}', line))
        text = re.sub(r'\{\w+\}', '', line).strip()
        vis, text = text[0], text[1:].strip()
        text = re.sub(r'^<[^>]+>\s*', '', text)
        if '(' in text:
            name = text[:text.index('(')].strip()
            params = text[text.index('(') + 1:text.rindex(')')]
            ptypes = tuple(norm(p.split(':', 1)[1]) for p in split_params(params)) if params.strip() else ()
            rest = text[text.rindex(')') + 1:]
            ret = norm(rest.split(':', 1)[1]) if ':' in rest else None
            kind = "ctor" if name == type_name else "method"
            members[(kind, name, ptypes)] = {"vis": vis, "ret": ret, "static": "static" in mods, "abstract": "abstract" in mods}
        else:
            name, typ = [x.strip() for x in text.split(':', 1)]
            members[("field", name, ())] = {"vis": vis, "type": norm(typ), "static": "static" in mods, "final": "final" in mods}
    return members


def javap(classes, fqcn):
    out = subprocess.run(["javap", "-p", "-cp", str(classes), fqcn], capture_output=True, text=True)
    if out.returncode != 0:
        raise RuntimeError(out.stderr)
    return [l for l in out.stdout.splitlines() if not l.startswith("Picked up") and not l.startswith("Compiled from")]


def java_members(lines, simple, is_enum, is_interface):
    header, members = lines[0], {}
    for raw in lines[1:]:
        line = raw.strip().rstrip(';')
        if not line or line == "}" or line.startswith("static {}"):
            continue
        words = []
        rest = line
        while True:
            m = re.match(r'(public|private|protected|static|final|abstract|synchronized|native|transient|volatile|default)\s+', rest)
            if not m:
                break
            words.append(m.group(1)); rest = rest[m.end():]
        rest = re.sub(r'^<[^>]+>\s*', '', rest)
        rest = re.sub(r'\s+throws\s+.*$', '', rest)
        vis = next((VIS_WORD[w] for w in words if w in VIS_WORD), "~")
        if '(' in rest:
            before, params = rest[:rest.index('(')], rest[rest.index('(') + 1:rest.rindex(')')]
            parts = before.rsplit(' ', 1)
            if len(parts) == 1:
                ret, name = None, norm(parts[0])
            else:
                ret, name = norm(parts[0]), parts[1]
            ptypes = tuple(norm(p) for p in split_params(params)) if params.strip() else ()
            kind = "ctor" if name == simple else "method"
            if '$' in name or (is_enum and name in ("values", "valueOf")):
                continue
            if is_enum and kind == "ctor" and vis == "-" and not ptypes:
                continue
            members[(kind, name, ptypes)] = {"vis": vis, "ret": ret, "static": "static" in words,
                                             "abstract": "abstract" in words and not is_interface}
        else:
            typ, name = rest.rsplit(' ', 1)
            if '$' in name:
                continue
            if is_enum and norm(typ) == simple and "static" in words and "final" in words:
                members[("literal", name, ())] = {}
                continue
            members[("field", name, ())] = {"vis": vis, "type": norm(typ), "static": "static" in words, "final": "final" in words}
    return header, members


def main():
    uml_dir, classes = Path(sys.argv[1]), Path(sys.argv[2])
    types, gens, reals = parse_uml(uml_dir)
    fq = {p.stem: ".".join(p.relative_to(classes).with_suffix("").parts)
          for p in classes.rglob("*.class") if "$" not in p.stem}
    errors, infos, checked, pending = [], [], 0, []
    for name, info in sorted(types.items()):
        if name not in fq:
            pending.append(name)
            continue
        checked += 1
        is_enum, is_iface = info["kind"] == "enum", info["kind"] == "interface"
        header, jmem = java_members(javap(classes, fq[name]), name, is_enum, is_iface)
        # strip the type's own type-parameter list (e.g. Repository<T extends BaseEntity, ID>)
        pos = header.find(fq[name])
        if pos >= 0 and header[pos + len(fq[name]):].startswith("<"):
            depth, i = 0, pos + len(fq[name])
            while i < len(header):
                depth += {"<": 1, ">": -1}.get(header[i], 0)
                i += 1
                if depth == 0:
                    break
            header = header[:pos + len(fq[name])] + header[i:]
        # type kind and modifiers (javap prints enums as "final class X extends java.lang.Enum<X>")
        jkind = "enum" if re.search(r'extends java\.lang\.Enum<', header) else \
            "interface" if " interface " in f" {header} " else \
            "abstract class" if " abstract class " in f" {header} " else "class"
        if jkind != info["kind"]:
            errors.append(f"{name}: kind is '{jkind}' in Java, '{info['kind']}' in UML")
        if info["final"] and not is_enum and " final " not in f" {header} ":
            errors.append(f"{name}: UML <<final>> but Java class is not final")
        # supertypes
        ext = re.search(r'\bextends\s+(.+?)(?:\s+implements\s+|\s*\{)', header)
        imp = re.search(r'\bimplements\s+(.+?)\s*\{', header)
        jsupers = set()
        for grp in (ext, imp):
            if grp:
                jsupers |= {re.sub(r'<.*$', '', norm(s)) for s in split_params(grp.group(1))}
        jsupers -= {"Object", "Enum"} | {s for s in jsupers if s.startswith("Enum")}
        usupers = {b for a, b in gens + reals if a == name}
        if jsupers != usupers:
            errors.append(f"{name}: supertypes Java {sorted(jsupers)} vs UML {sorted(usupers)}")
        # members
        umem = uml_members(name, info)
        for key, u in umem.items():
            j = jmem.get(key)
            label = f"{name}.{key[1]}({', '.join(key[2])})" if key[0] in ("ctor", "method") else f"{name}.{key[1]}"
            if j is None:
                errors.append(f"MISSING in Java: {key[0]} {label}")
                continue
            for attr in ("vis", "ret", "type", "static", "final", "abstract"):
                if attr in u and u[attr] != j.get(attr):
                    errors.append(f"MISMATCH {label}: {attr} UML={u[attr]!r} Java={j.get(attr)!r}")
        for key, j in jmem.items():
            if key not in umem:
                label = f"{name}.{key[1]}({', '.join(key[2])})" if key[0] in ("ctor", "method") else f"{name}.{key[1]}"
                if j.get("vis") == "-":
                    infos.append(f"private helper not in UML: {key[0]} {label}")
                else:
                    errors.append(f"EXTRA non-private Java member not in UML: {key[0]} {label}")
    print("UML-to-Java conformance check")
    print(f"types compared: {checked}; UML types not yet implemented: {len(pending)}")
    for i in infos:
        print("INFO ", i)
    for e in errors:
        print("ERROR", e)
    if checked == 0:
        errors.append("no compiled UML types found in the classes directory (build missing or failed)")
        print("ERROR", errors[-1])
    print("RESULT:", "PASS" if not errors else f"FAIL ({len(errors)} errors)")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
