# Production workflow inventory — phase 6

Source: read-only inspection of the live Worker source backup. These notes capture visible production workflow behaviour for native parity planning. They do not claim that these screens or workflows have been implemented in Android.

## Cashier POS
- Cashier landing screen greets the signed-in user and displays the assigned branch; there is no branch selector.
- Catalogue includes active, saleable items excluding internal-use items. Search matches item name and unit of measure.
- Catalogue cards show item/service type, unit, price, and available stock for stock items.
- Cart supports multiple lines, editable quantities, +/- controls, line totals, clear cart and checkout.
- Quantity step is fractional for kilogram units and whole-unit for other units in the inspected UI.
- Checkout is launched only when the cart has lines. Payment details and final validation are handled in checkout/server workflow; preserve the payment contract already documented.
- Voided sales are excluded from sales totals.

## Cashier sales history
- “My Sales” is a dedicated personal sales dashboard with separate Sales Transactions and Cashier Transaction PDFs views.
- It offers a New sale shortcut and shows the count of recorded/visible personal transactions.
- Cashier history is personal, consistent with the API's own-sales scope. Do not merge other cashiers' receipts into this view.

## Cashier stock and low-stock workflows
- Low-stock screen lists active saleable STOCK items at or below their configured minimum stock (default threshold 5 when no minimum is stored), sorted from lowest stock upward.
- Cashier can open the stock request form from low-stock view.
- Stock request form captures item/supply, quantity, unit, priority and reason; request status and management note are displayed in the request history.
- Cashier may delete their own rejected request when allowed by server policy.
- Stock request status labels include PENDING, APPROVED, REJECTED, ORDERED and SUPPLIED.

## Branch transfers
- New transfer captures source branch, destination branch and one or more item/quantity lines.
- Cashier and manager source branch is read-only and comes from their assigned branch. Admin can choose source branch.
- Destination must be another branch.
- Transfer catalogue includes active stock items and supported non-stock/internal goods; services are excluded.
- Transfer draft can add multiple lines before submission.
- Transfer history shows route, line items, status, sender and creation time.
- Production UI presents “Confirm received” and “Reject” actions only for an in-transit transfer when the current user is admin, or accountant assigned to the destination branch. Admin can archive completed/rejected transfers.
- Server-side API rules remain authoritative; managers/cashiers cannot receive or reject, even if a client is modified.

## Quotations and invoices
- Documents home offers New quotation, New invoice, Document register, and administrator-only Branch details.
- Register actions include view/manage, edit where permitted, remove, PDF download, print, WhatsApp/email share, and quote-to-invoice conversion when eligible.
- Cashier edit permission is limited to their own created document; converted quotes cannot be edited. Manager/admin scopes are enforced server-side.
- Official document numbers are server allocated. Offline drafts must use temporary local identifiers and must not claim an official number until server creation succeeds.

## Reports and exports
- Daily sales report supports from/to dates and branch filter, with an explicit Apply Filters / Refresh action.
- Filtered sales can be exported to Excel and PDF. Financial report area displays sales by USD and ZiG, and order/expenditure summary.
- Customer sales summary is included in the reports screen.
- Export should operate on the currently selected filters and must handle empty results without producing misleading files.

## Accounting and finance
- Accounting workspace is administrator-only in the inspected UI.
- It supports branch selection including consolidated “All branches”, chart of accounts with activate/deactivate/delete controls, journal list, draft posting, posted-journal status, and trial balance rows by account/currency.
- Journal creation and posting are distinct operations. Preserve balanced-entry validation and do not present a draft as posted.
- Accounting reports and final reports are separate loaded datasets; retain their date and branch filters and server error states.

## Customer and supplier databases
- Customer cards display contact details, address, sales count/total and outstanding balance. Customer actions include edit, deactivate and delete.
- Supplier database is a dedicated supplier panel.
- Preserve customer balances and sales links; deleting or deactivating a customer must not silently rewrite historical receipts.

## Native implementation safeguards
- UI inventory is not a substitute for the full API contract. Server permissions, validation and revision checks always win.
- Offline mode must distinguish local drafts/pending actions from confirmed server records.
- Never locally finalize a transfer receive/reject, document numbering, journal posting, voucher payment, or other authoritative financial/inventory action.
- No production endpoint was called and no live data was changed during this inspection.
- No APK build or device test is claimed by this commit.
