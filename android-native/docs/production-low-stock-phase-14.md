# Cashier Low Stock — Phase 14

## Implemented
- Added a dedicated native Low Stock screen for cashier accounts.
- Uses the cashier's already assigned branch POS snapshot; no branch selector is shown.
- Lists active, saleable catalogue items classified as STOCK where available stock is at or below the configured minimum.
- Reads `minStock` and `minimumStock` when supplied by the POS item payload; uses the production-documented default minimum of 5 when no minimum is supplied.
- Sorts the low-stock list by available quantity.
- The Request This Item action opens the existing cashier Stock Requests screen with the item name prefilled; the cashier still reviews quantity, unit, priority and reason before submission.
- The existing stock request endpoint remains authoritative for submission and approval.

## Boundaries
- This screen uses the branch snapshot already loaded for the signed-in cashier. Its freshness is therefore the freshness of that snapshot; it does not claim live refresh while offline.
- No stock is adjusted by viewing low-stock items or preparing a request.
- The request is submitted through the existing authenticated stock-request flow; it is not marked approved or supplied locally.
- No production endpoint was called and no live records were changed.

## Verification still required
- Confirm exact low-stock item minimum field naming against live item samples without mutating production.
- Compile and exercise this screen in a native build after the user authorizes the final build.
- Verify the list and request flow against an isolated test branch and cashier account.
