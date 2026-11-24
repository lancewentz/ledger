package com.lance.ledger.report;

import java.util.List;

/** A group of report lines, such as Assets or Revenue, and their total. */
public record ReportSection(List<ReportLine> lines, String total) {
}
