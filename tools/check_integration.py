"""Cross-diagram integration check: operations that coordinating services rely on must exist
in the defining interface/DTO (taken from the approved transaction and recovery rules)."""
import re, sys
from pathlib import Path
folder = Path(sys.argv[1])
def body(diagram, type_name):
    text = (folder / f"{diagram}.puml").read_text()
    m = re.search(r'^\s*(?:abstract\s+class|class|interface|enum)\s+(?:"[^"]*"\s+as\s+)?' + type_name + r'\b(?![^\n]*<<(?:ref|D\d|external)>>)[^\n]*\{(.*?)^\s*\}', text, re.S | re.M)
    return m.group(1) if m else None
REQUIRED = {  # consumer -> (defining diagram, type, [operations])
 "Order→Loyalty":   ("D6", "LoyaltyService", ["quoteRedemption", "redeemReward", "findRedemption", "awardPoints", "reverseForReference"]),
 "Order→Payment":   ("D4", "PaymentService", ["processCardPayment", "createCounterPayment", "confirmCounterPayment", "findOpenPayment",
                                              "findSuccessfulPayment", "getPaymentHistory", "cancelPendingPayment", "requestRefund", "getPaymentResult"]),
 "Order→Inventory": ("D3", "InventoryService", ["hasSufficientStock", "deductForMenuItem"]),
 "Order→Menu":      ("D3", "MenuService", ["getMenuItemSummary", "isOrderable"]),
 "*→Account":       ("D2", "AccountService", ["hasRole", "isActiveCustomer", "isActiveAccount", "getAccountSummary", "findAccountSummaryByCustomerId"]),
 "Event→Workspace": ("D5", "WorkspaceService", ["reserveForEvent", "cancelReservation", "getWorkspaceSummary"]),
 "Ws/Event→Payment":("D4", "PaymentService", ["processCardPayment", "createCounterPayment", "confirmCounterPayment", "findOpenPayment",
                                              "findSuccessfulPayment", "cancelPendingPayment"]),
 "RedemptionResult":("D6", "RedemptionResult", ["getTransactionId", "getRewardId", "getDiscountAmount", "getPointsRedeemed"]),
 "RedemptionQuote": ("D6", "RedemptionQuote", ["isEligible", "getDiscountAmount", "getPointsCost"]),
 "PaymentResult":   ("D4", "PaymentResult", ["isSuccessful", "isPending", "getPaymentId", "getPayableId", "getPayableType", "getCompletedAt", "getMethodType"]),
 "Order (model)":   ("D4", "Order", ["applyRewardDiscount", "confirmRewardRedemption", "removeRewardDiscount", "hasRedeemedReward", "markPaid", "cancel", "isAwaitingPayment"]),
 "LoyaltyAccount":  ("D6", "LoyaltyAccount", ["earnPoints", "redeemPoints", "reverseTransaction", "findTransaction", "isReversed", "canRedeem"]),
 "CafeEvent":       ("D5", "CafeEvent", ["confirmRegistration", "cancelRegistration", "cancel", "hasCapacity", "register"]),
 "Reservation":     ("D5", "Reservation", ["forEvent", "forCustomer", "confirm", "cancel", "requiresPayment", "isActive"]),
 "TransactionMgr":  ("D1", "TransactionManager", ["begin", "commit", "rollback", "isTransactionActive", "rollbackActiveTransaction"]),
 "Report→Order":    ("D4", "OrderService", ["getSalesSummary"]),
 "Report→Payment":  ("D4", "PaymentService", ["getRevenueSummary"]),
 "Report→Inventory":("D3", "InventoryService", ["getStockSummary", "getLowStockItems"]),
 "Report→Workspace":("D5", "WorkspaceService", ["getOccupancySummary"]),
 "Report→Event":    ("D5", "EventService", ["getAttendanceSummary"]),
 "Report→Loyalty":  ("D6", "LoyaltyService", ["getLoyaltySummary"]),
 "Report→Employee": ("D7", "EmployeeService", ["getLaborSummary"]),
 "Employee→Account":("D2", "AccountService", ["hasRole", "isActiveAccount"]),
 "Employee (model)":("D7", "Employee", ["clockIn", "clockOut", "terminate", "getOpenTimeEntry", "getAccountId"]),
 "TimeEntry":       ("D7", "TimeEntry", ["getHourlyRateSnapshot", "getWorkedHours", "close", "isOpen"]),
 "Shift":           ("D7", "Shift", ["cancel", "overlaps"]),
 "ShiftRepository": ("D7", "ShiftRepository", ["findByEmployeeBetween", "findBetween"]),
 "Report (model)":  ("D8", "Report", ["generate", "collectData", "getReportType"]),
 "StockLevelSumm.": ("D3", "StockLevelSummary", ["getItemId", "getQuantityOnHand", "isBelowReorderLevel"]),
}
fails = 0
for label, (d, t, ops) in REQUIRED.items():
    b = body(d, t)
    if b is None:
        print(f"FAIL {label}: {t} not defined in {d}"); fails += 1; continue
    missing = [o for o in ops if not re.search(r'[+~#-]\s*' + o + r'\(', b)]
    print(("FAIL" if missing else "ok  "), f"{label:17} {d}:{t}", ("missing " + ", ".join(missing)) if missing else f"{len(ops)} operations present")
    fails += bool(missing)
print("INTEGRATION RESULT:", "PASS" if not fails else f"FAIL ({fails})")
sys.exit(1 if fails else 0)
