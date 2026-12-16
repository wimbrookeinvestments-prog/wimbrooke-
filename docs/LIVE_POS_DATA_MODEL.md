# Live POS Data Model — Read-only Inventory

Date inspected: 2026-12-16
Source: production D1 database `wimbrooke_enterprise`, read-only SQL.
Purpose: document the live shape for the isolated rebuild branch. No business payload values or customer/staff details are copied into this document.

## Storage layout

- `app_records` is keyed by `(record_type, record_id)`; columns are `record_type`, `record_id`, `payload` (JSON text), and `updated_at`.
- The live database currently reports two application record types:
  - `pos_state`: 1 record.
  - `cashier_sale_idempotency`: 88 records.
- `cashier_sale_idempotency` payload contains `staffId` and a nested `sale` object. The idempotency record ID is the request key; preserve stable client request IDs and never replay a sale as a new sale.
- Most operational entities are nested in the single `pos_state` JSON document. This means rebuild persistence must preserve branch scoping and concurrency semantics; do not split or migrate data without an explicit migration plan and reconciliation.

## POS state top-level fields

Observed fields include:
- Company and configuration: `company`, `currencySettings`, `vatRate`, `exchangeRateZiGPerUSD`, `receiptSettings`, `autoPrint`.
- Catalogue and stock: `items`, `assets`, `branchStock`.
- Branches and people: `branches`, `employees`, `branchEmployees`, `customers`, `branchCustomers`, `suppliers`.
- Sales and documents: `sales`, `lastReceipt`, `orders`, `branchOrders`, `vouchers`, `branchVouchers`.
- Accounting and finance: `journal`, `branchJournal`, `wallets`, `branchWallets`, `walletsByCurrency`, `branchWalletsByCurrency`.
- UI/session workspace state: `activeBranch`, `activeTab`, `cart`, `catalogFilter`, `searchQuery`, `salesPeriod`, `selectedCustomerId`, `selectedDocType`.

## Observed object shapes

### Catalogue item
A sampled item includes:
- Identity and description: `id`, `name`, `description`, `type`, `uom`.
- Price and stock controls: `price`, `stock`, `minStock`, `maxStock`, `reorderQty`.
- Availability flags: `active`, `saleable`, `internalUse`.

### Sale
A sampled sale includes:
- Identity and attribution: `id`, `branch`, `cashierName`, `cashierUsername`, `createdById`, `date`.
- Customer/document: `customer`, `customerId`, `docType`.
- Currency and totals: `currency`, `exchangeRate`, `subtotal`, `vat`, `total`, `baseUsdSubtotal`, `baseUsdTotal`.
- State and accounting: `status`, `paymentVerificationPending`, `accountingStatus`, `accountingJournalId`.
- Detail arrays: `lines`, `payments`.
- Sample sale line fields: `id`, `name`, `type`, `uom`, `qty`, `unitPrice`, `total`, `baseUsdUnitPrice`, `baseUsdTotal`.
- Sample payment fields: `mode`, `amount`.

### Branch stock and balances
- `branchStock` is an object keyed by branch, then item ID, with numeric quantities.
- `branchWallets` is an object keyed by branch, then payment mode.
- `branchWalletsByCurrency` is an object keyed by branch and currency/payment mode.
- The sampled live payment modes include `CASH`, `CREDIT`, `BANK / SWIPE`, `DIRECT DEPOSIT`, and `ECOCASH`. Preserve all configured modes and do not hard-code only this sample.
- Top-level `wallets` and `walletsByCurrency` also exist; preserve their separate meaning from branch balances.

### Receipt configuration
A sampled branch receipt configuration includes `name`, `address`, `phone`, `cell`, `tin`, `footer`, and `paperWidth`. Receipt configuration is branch-specific.

## Important design implications

1. Treat `pos_state` as a structured domain snapshot, not a flat UI blob. Separate domain data from transient UI state in the new app while retaining a compatible import/export adapter.
2. Inventory the full set of nested fields and all actions before creating normalized tables. Empty sample arrays do not prove a module is unused or that its schema is known.
3. Branch-specific stock, customers, employees, journals, orders, vouchers, wallet balances, and receipt settings must remain branch-scoped.
4. Sales must preserve multiple line items and multiple payment splits, original currency, exchange rate, tax, base-USD totals, status, verification state, and accounting linkage.
5. Payment modes must be configuration-driven. ECOCASH and all other existing payment modes and virtual balances must remain available.
6. Keep cashier sale idempotency durable across retries and offline synchronization. A queued sale must only be removed after the server confirms the matching request key.
7. Do not mark an offline electronic payment verified merely because the sale sync succeeded. Preserve pending verification until the authorised verification flow completes.
8. Never use production payloads as test fixtures. Structural inspection above queried JSON keys/types only; no production writes were made.

## Limits of this inspection

- This is a structural inventory from live production, not an end-to-end test.
- The current sample has empty or absent representative entries for some arrays (for example customers, suppliers, orders and vouchers); their full item schemas must be read from deployed Worker validation/normalization code before implementation.
- The deployed Worker remains the authoritative behavior reference because the GitLab source branch is not identical to the active production version.
- No D1 rows, Worker code, production settings, or live deployments were modified.
