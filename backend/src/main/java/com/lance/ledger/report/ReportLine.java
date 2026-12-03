package com.lance.ledger.report;

import com.lance.ledger.account.AccountType;

/**
 * One line of a balance sheet or income statement: an account and its balance in its normal direction (DESIGN.md
 * §5.1), so a negative amount means the account sits on its abnormal side. The computed "Current year net income" and
 * "Retained earnings" lines on the balance sheet have no account, so their {@code accountId} and {@code code} are null.
 */
public record ReportLine(Long accountId, String code, String name, AccountType type, String amount) {
}
