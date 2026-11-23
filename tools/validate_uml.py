#!/usr/bin/env python3
"""Muse Cafe UML validator.

Checks a set of PlantUML class-diagram files against the approved type manifest:
  1. finds fully defined types (class / abstract class / interface / enum)
  2. excludes collapsed references (<<ref>>, <<D1>>..<<D8>>, <<external>>)
  3. handles quoted names, aliases, generic declarations and stereotypes
  4. detects duplicate definitions across files
  5. compares definitions with the 158-type manifest (missing / unexpected / wrong diagram)
  6. reports unresolved type references in relationships and member signatures
Rendering is NOT checked here (requires a PlantUML runtime).

Usage: python3 -I validate_uml.py <dir-with-Dn.puml> [--partial]
  --partial: only diagrams present are expected to be complete; types belonging to
             absent diagrams are reported as "pending" rather than missing.
"""
import re
import sys
from collections import defaultdict
from pathlib import Path

MANIFEST = {
    "D1": "BaseEntity Money TimeRange MetricSummary PayableType Role DomainException ValidationException "
          "NotFoundException Request Response Route RequestRouter BaseController ServiceRegistry Repository "
          "DatabaseConnection TransactionManager Transaction TransactionStatus JdbcTransactionManager AuditLogger "
          "AuditEntry AuditAction DefaultAuditLogger PaymentProcessor ProcessorRequest ProcessorResponse "
          "StubCardPaymentProcessor MessageService Message MessageType EmailMessageService MuseCafeApplication",
    "D2": "AccountController AccountService AccountServiceImpl AccountCredentialVerifier AccountSummary UserAccount "
          "CustomerProfile AccountStatus UserAccountRepository CredentialVerifier AuthenticatedPrincipal PasswordHasher "
          "DefaultPasswordHasher Session SessionManager AuthenticationManager AuthorizationManager AccessDeniedException",
    "D3": "MenuController MenuService MenuServiceImpl MenuItemSummary MenuCategory MenuItem MenuCategoryRepository "
          "MenuItemRepository InventoryController InventoryService InventoryServiceImpl StockLevelSummary InventoryItem "
          "StockMovement Recipe RecipeIngredient Supplier MovementType UnitOfMeasure InventoryItemRepository "
          "RecipeRepository SupplierRepository",
    "D4": "OrderController OrderService OrderServiceImpl OrderSummary Order OrderItem OrderStatus OrderType "
          "OrderRepository PaymentController PaymentService PaymentServiceImpl PaymentRequest PaymentResult Payment "
          "CardPayment CounterPayment Refund Receipt PaymentStatus RefundStatus PaymentMethodType PaymentRepository",
    "D5": "WorkspaceController WorkspaceService WorkspaceServiceImpl WorkspaceSummary ReservationSummary Workspace "
          "HotDesk MeetingRoom Reservation WorkspaceType ReservationStatus ReservationPurpose WorkspaceRepository "
          "ReservationRepository EventController EventService EventServiceImpl EventSummary CafeEvent "
          "EventRegistration EventStatus RegistrationStatus EventRepository",
    "D6": "LoyaltyController LoyaltyService LoyaltyServiceImpl RewardSummary RedemptionQuote RedemptionResult "
          "LoyaltyAccount PointsTransaction Reward Tier PointsTransactionType LoyaltyAccountRepository RewardRepository",
    "D7": "EmployeeController EmployeeService EmployeeServiceImpl EmployeeSummary ShiftSummary Employee Shift "
          "TimeEntry Position EmploymentStatus ShiftStatus EmployeeRepository ShiftRepository",
    "D8": "ReportController ReportService ReportServiceImpl Report SalesReport InventoryReport ReservationReport "
          "EventReport LoyaltyReport StaffReport ReportCriteria ReportType",
}
MANIFEST = {d: s.split() for d, s in MANIFEST.items()}
EXPECTED_TOTAL = 158

# Types that may appear in signatures without a UML definition.
PLATFORM = set("""UUID String int long boolean void Object BigDecimal LocalDate LocalDateTime Duration
List Set Map Optional Collection Class ThreadLocal Predicate RuntimeException T ID java.sql.Connection
java.util.logging.Logger""".split())

DECL = re.compile(
    r'^\s*(?P<kind>abstract\s+class|abstract|class|interface|enum)\s+'
    r'(?:"(?P<qname>[^"]+)"|(?P<name>[A-Za-z_][\w.]*))'
    r'(?:<(?!<)[^>]*>)?'                     # unquoted generic: class Foo<T> (never a <<stereotype>>)
    r'(?:\s+as\s+(?P<alias>[A-Za-z_]\w*))?'
    r'(?P<rest>.*)$')
STEREO = re.compile(r'<<\s*([^>]+?)\s*>>')
COLLAPSED = re.compile(r'^(ref|D[0-9]|external)$')
REL = re.compile(
    r'^\s*(?P<a>[A-Za-z_]\w*)\s*(?:"[^"]*"\s*)?'
    r'(?P<arrow>[-.*o<|>\[\]#\w,=]*(?:--|\.\.|-\[|\.\[)[-.*o<|>\[\]#\w,=]*)\s*'
    r'(?:"[^"]*"\s*)?(?P<b>[A-Za-z_]\w*)\s*(?::.*)?$')
TYPE_TOKEN = re.compile(r'[A-Za-z_][\w.]*')


def strip_generics(name):
    return re.sub(r'<.*$', '', name).strip()


def parse(path):
    """Return (definitions, collapsed, members_by_type, relationships, problems)."""
    defs, collapsed, members, rels, problems = [], set(), defaultdict(list), [], []
    depth, current, in_note, in_legend = 0, None, False, False
    for lineno, raw in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        line = raw.strip()
        if not line or line.startswith("'"):
            continue
        low = line.lower()
        if in_note:
            if low.startswith("end note"):
                in_note = False
            continue
        if in_legend:
            if low.startswith("endlegend"):
                in_legend = False
            continue
        if re.match(r'^note\b', low) and not re.search(r'\bnote\b.*:\s*\S', line) or low.startswith("note on link"):
            in_note = True
            continue
        if low.startswith("legend"):
            in_legend = True
            continue
        if current is not None:
            if line == "}":
                current = None
                continue
            if line != "--":
                members[current].append((lineno, line))
            continue
        if low.startswith("package "):
            depth += line.count("{") - line.count("}")
            continue
        if line == "}":
            depth -= 1
            continue
        m = DECL.match(raw)
        if m and m.group("kind"):
            ident = m.group("alias") or strip_generics(m.group("qname") or m.group("name"))
            stereos = STEREO.findall(m.group("rest") or "")
            is_collapsed = any(COLLAPSED.match(s) for s in stereos)
            if is_collapsed:
                collapsed.add(ident)
            else:
                defs.append((ident, m.group("kind"), lineno))
            if (m.group("rest") or "").rstrip().endswith("{"):
                current = ident if not is_collapsed else "__collapsed__"
                if is_collapsed:
                    problems.append(f"{path.name}:{lineno} collapsed reference '{ident}' has a body")
            continue
        r = REL.match(raw)
        if r and ("-" in r.group("arrow") or "." in r.group("arrow")):
            rels.append((lineno, r.group("a"), r.group("b"), r.group("arrow")))
    return defs, collapsed, members, rels, problems


def signature_types(member):
    """Extract type names used in a member line (attributes, parameters, return types)."""
    text = re.sub(r'\{[^}]*\}', '', member)            # drop {static}/{final}/{abstract}
    text = re.sub(r'^[-+#~]\s*', '', text)
    text = re.sub(r'^<[^>]*>\s*', '', text)            # method type parameter <T>
    types = []
    for part in re.findall(r':\s*([^,()]+)', text):
        part = part.replace("...", "").replace("[]", "")
        types += [t for t in TYPE_TOKEN.findall(part) if t not in ("extends",)]
    return types


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    folder, partial = Path(sys.argv[1]), "--partial" in sys.argv
    files = sorted(folder.glob("D[1-8].puml"))
    present = {f.stem for f in files}
    errors, warnings = [], []
    where = defaultdict(list)
    all_defined, report_rows = set(), []

    parsed = {}
    for f in files:
        defs, collapsed, members, rels, problems = parse(f)
        parsed[f.stem] = (defs, collapsed, members, rels)
        errors += problems
        for ident, kind, lineno in defs:
            where[ident].append(f"{f.stem}:{lineno}")
            all_defined.add(ident)
        report_rows.append((f.stem, len(defs), len(collapsed)))

    # 4. duplicates
    for ident, locs in sorted(where.items()):
        if len(locs) > 1:
            errors.append(f"DUPLICATE definition of {ident}: {', '.join(locs)}")

    # 5. manifest comparison
    owner = {t: d for d, ts in MANIFEST.items() for t in ts}
    manifest_total = sum(len(v) for v in MANIFEST.values())
    if manifest_total != EXPECTED_TOTAL:
        errors.append(f"manifest lists {manifest_total} types, expected {EXPECTED_TOTAL}")
    pending = []
    for d, types in MANIFEST.items():
        for t in types:
            locs = where.get(t, [])
            if d in present:
                if not locs:
                    errors.append(f"MISSING: {t} not defined in {d}")
                elif not any(l.startswith(d + ":") for l in locs):
                    errors.append(f"WRONG DIAGRAM: {t} defined at {locs}, expected {d}")
            elif not locs:
                pending.append(t)
            else:
                errors.append(f"WRONG DIAGRAM: {t} defined at {locs}, expected {d} (absent)")
    for t in sorted(all_defined - owner.keys()):
        errors.append(f"UNEXPECTED type not in manifest: {t} at {where[t]}")

    # 6. unresolved references
    known = set(owner) | PLATFORM
    for d, (defs, collapsed, members, rels) in parsed.items():
        declared_here = {x[0] for x in defs} | collapsed
        for lineno, a, b, arrow in rels:
            for end in (a, b):
                if end not in declared_here and not end.startswith("P_") and not end.startswith("N_"):
                    errors.append(f"{d}:{lineno} relationship endpoint '{end}' not declared in this diagram")
        for ident, lines in members.items():
            if ident == "__collapsed__":
                continue
            for lineno, line in lines:
                if re.fullmatch(r'[A-Z_][A-Z0-9_]*', line):   # enum literal
                    continue
                for t in signature_types(line):
                    if t not in known:
                        errors.append(f"{d}:{lineno} unresolved type '{t}' in {ident}: {line}")
                    elif t in owner and owner[t] not in present and partial:
                        warnings.append(f"{d}:{lineno} '{t}' resolves to {owner[t]} (not in this batch)")

    # 7. interface / implementation signature consistency (XxxService vs XxxServiceImpl)
    def public_methods(d, ident):
        lines = parsed[d][2].get(ident, [])
        return {re.sub(r'\s+', ' ', l) for _, l in lines
                if l.startswith('+') and '(' in l and not re.match(r'\+\s*' + ident + r'\(', l)}
    for d, (defs, _, _, _) in parsed.items():
        names = {x[0] for x in defs}
        for impl in sorted(n for n in names if n.endswith('ServiceImpl')):
            iface = impl[:-4]
            if iface in names:
                missing = public_methods(d, iface) - public_methods(d, impl)
                extra = public_methods(d, impl) - public_methods(d, iface)
                for m in sorted(missing):
                    errors.append(f"{d}: {impl} does not implement {iface} method: {m}")
                for m in sorted(extra):
                    errors.append(f"{d}: {impl} has public method not in {iface}: {m}")

    # report
    print("Muse Cafe UML validation")
    print("files:", ", ".join(f.name for f in files) or "(none)")
    for stem, n_def, n_ref in report_rows:
        exp = len(MANIFEST.get(stem, []))
        print(f"  {stem}: {n_def} defined (manifest {exp}), {n_ref} collapsed references")
    print(f"defined in batch: {len(all_defined)}; manifest total: {manifest_total}")
    if partial:
        print(f"pending (diagrams not yet supplied): {len(pending)}")
    else:
        if len(all_defined) != EXPECTED_TOTAL:
            errors.append(f"TOTAL: {len(all_defined)} defined, expected {EXPECTED_TOTAL}")
    for w in warnings:
        print("WARN ", w)
    for e in errors:
        print("ERROR", e)
    print("RESULT:", "PASS" if not errors else f"FAIL ({len(errors)} errors)")
    print("Rendering: not checked by this script (run `java -jar plantuml.jar -checkonly D*.puml`).")
    return 0 if not errors else 1


if __name__ == "__main__":
    sys.exit(main())
