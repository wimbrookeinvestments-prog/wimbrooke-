# Cashier PDF design parity review

Reference: the original production client in `backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on the read-only reference branch `native-apk-live-production`.

## Original production transaction-report layout

The original `downloadCashierTransactionsPdf` produces an A4 report with:
- WIMBROOKE INVESTMENTS (PVT) LTD heading and period-specific title.
- Cashier, branch, date range, generated timestamp and page number.
- Dark-blue divider.
- Light-grey receipt heading bands with receipt ID and right-aligned status; voided status is red.
- Date, customer, cashier, branch/currency details.
- Four aligned item columns: ITEM / SERVICE, QTY, UNIT PRICE and LINE TOTAL.
- Payment details, totals, void date and reason.
- Register summary with transaction count, void count, active USD sales and active ZiG sales.
- Separate period-specific PDF downloads.

## Native transaction-report implementation review

A fresh source review of `createCashierTransactionsPdf` in `MainActivity.kt` confirms that the native implementation currently includes the A4 page, company and period headings, cashier/branch/date range, generated timestamp and page number, blue divider, grey receipt bands, red void status, four aligned item columns, payment/total and void details, and register summary.

The native screen also includes separate daily, weekly, monthly and yearly exports, plus a selected-date picker and a selected-day PDF action. The report generator filters the supplied sales to the requested period and does not mutate the source sales.

This is a source-level feature/layout comparison only. No generated native PDF was rendered side-by-side against a production PDF in this review, so exact visual parity is not yet device/render verified.

## Original production receipt layout and remaining parity work

The original production receipt uses branch-specific receipt settings and supports 58mm, 80mm, 110mm and A4 paper (defaulting to 80mm when no valid setting exists). It includes the Wimbrooke logo, configured company name/address/phone/cell/TIN, receipt/date/cashier/client/payment details, item rows, total, amount paid and credit balance due, with serrated receipt edges in the preview.

The native receipt generator currently reads cached branch receipt settings and supports 58mm, 80mm, 110mm and A4 page widths. It includes the Wimbrooke logo, configured company/contact/TIN details, receipt and customer details, item rows, subtotal, payment legs, total, status and provisional-offline warning. However, exact production parity still requires checking amount-paid/credit-balance details, serrated receipt edge treatment, text wrapping and layout at each paper width against rendered production examples. Do not describe the receipt PDF as visually identical until those comparisons are completed.

## Safe preservation requirements

- Preserve the original production report structure and receipt artwork; do not redesign either PDF.
- Keep selected-date and daily/weekly/monthly/yearly report exports.
- Keep receipt paper widths at 58mm, 80mm, 110mm and A4.
- Preserve provisional-offline warnings; never imply a provisional receipt is server verified.
- PDF export must not alter or delete source sales.

No production files, records, endpoints or live services are changed by this review. No APK build or device test has been run.
