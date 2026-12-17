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

## Receipt PDF parity finding

The original production receipt PDF uses branch-specific receipt settings and supports 58mm, 80mm, 110mm and A4 paper (defaulting to 80mm when no valid setting exists). It prints the Wimbrooke logo, configured company name/address/phone/cell/TIN, receipt/date/cashier/client/payment details, item rows, total, amount paid and credit balance due, with serrated receipt edges in the preview. The current native receipt PDF is hard-coded to A4, uses a simplified header, and does not yet reproduce the configured thermal widths, branch receipt settings, payment-history settlement/credit balance details, or serrated paper treatment. The native receipt must not be described as design-identical until those differences are resolved and compared. Preserve the existing native provisional-offline warning and do not imply an offline receipt is server verified.

## Next parity tasks

7. Implement branch-scoped receipt paper settings with production options (58mm, 80mm, 110mm, A4) and the production default.
8. Adapt native receipt PDF page dimensions, typography and item columns to the selected paper width.
9. Match the production receipt header, logo sizing, contact/TIN fields, payment and amount-paid/credit-balance calculations, and receipt edge treatment where applicable to PDF output.
10. Compare actual rendered PDFs for each paper width against production before declaring receipt PDF parity.
