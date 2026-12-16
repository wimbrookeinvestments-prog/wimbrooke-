# Native cashier history and PDF reports — phase 11

## Added to the native Android source

- Restored the three-level cashier history navigation: My Sales dashboard, Sales Transactions, and Cashier Transaction PDFs.
- The dashboard offers separate entry points for transaction history and PDF reports, plus New Sale and Refresh.
- The PDF screen offers daily, weekly, monthly and yearly reports.
- Export refreshes the signed-in cashier's own sales from `GET /api/cashier/sales` before generating a report.
- Reports use local calendar periods (Monday-start week), filter to the selected period, and open Android's document picker so the cashier chooses where to save the PDF.
- The PDF includes Wimbrooke heading, period, signed-in cashier, assigned branch, receipt ID/status, date, customer, currency, item name/quantity/unit/unit price/line total, payment summary, sale total, void date/reason when returned, and register totals split into USD and ZiG with voided count.
- PDF generation is read-only. It does not delete, edit, void, or mark sales paid.

## Remaining differences / verification

- The original web cashier PDF export keeps a local export-history list; native currently saves through Android's document picker but does not yet maintain that local PDF-history count/list.
- Exact branding, company logo/address/TIN, and the original PDF typography/layout still need to be connected from production settings.
- Confirm all date formats and sale line field names against a safe non-production fixture; no live API requests were made.
- No Gradle compile, APK build, or device test has been run. Source read-back checks are not a substitute for compilation/runtime testing.

## Safety and deployment

- Changes are on `native-apk-live-production-fresh` only.
- No live Worker, website, production database, account, or business record was changed.
- No APK build was started.
