# Cashier PDF design parity review

Reference: `backups/cloudflare/wimbrooke-enterprise-api-live-2026-12-11.js` on the read-only reference branch `native-apk-live-production`.

## Original production PDF layout observed

The production `downloadCashierTransactionsPdf` uses an A4 PDF with:
- Company heading: WIMBROOKE INVESTMENTS (PVT) LTD.
- Period-specific report title, cashier, branch, period dates, generated timestamp and page number.
- A dark blue horizontal divider.
- Each receipt in a light grey shaded heading row, with receipt ID and right-aligned status; voided rows use red text.
- Receipt date, customer, cashier and branch/currency details.
- Item table headings ITEM / SERVICE, QTY, UNIT PRICE and LINE TOTAL, with aligned numeric columns.
- Payment legs and total; void date and reason for voided transactions.
- A register summary with transaction count, void count, active USD sales and active ZiG sales.
- Automatic page breaks and a Wimbrooke-Cashier-period-date.pdf filename.

The original PDF export is text-led and does not embed the logo in this report. Do not add a logo or redesign the report without confirming that the original production PDF uses one.

## Native implementation comparison

The native Android PDF currently uses A4 and retains the company heading, period title, cashier/branch, period, receipt and sale information, payment, void details, and register totals. It is not yet visually identical: its receipt sections are currently plain text rather than shaded receipt bands, its item lines are not laid out in the original four-column table, and it does not yet reproduce the generated timestamp/page-number header on every page.

## Required parity work before calling PDFs complete

1. Port the original shaded receipt header band and voided red status treatment.
2. Recreate the four-column item table with aligned quantity, unit price and line total.
3. Repeat the complete header, generated timestamp and page number on each page.
4. Match the original spacing, typography hierarchy, divider and summary layout.
5. Preserve the selected-date filter and daily, weekly, monthly and yearly exports without changing source sales.
6. Compare generated native PDFs against the original layout before claiming visual parity.

No production files, records, endpoints or live services are changed by this review. No APK build or device test has been run.
