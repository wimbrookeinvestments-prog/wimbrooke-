# Cashier Split-Payment Contract

The live cashier sale endpoint accepts one or two payment legs. The currently inspected deployed-source snapshot validates these exact modes:

- CASH
- ECOCASH
- BANK / SWIPE
- DIRECT DEPOSIT
- CREDIT

The new cashier form now supports a second optional payment leg. The amounts must add up to the complete sale total; the core sale-draft validator enforces this before the command is queued. CREDIT still requires a customer name. Electronic legs created offline remain flagged for payment verification when replayed.

This is an observed allowlist in the inspected Worker source snapshot, not a claim that all payment methods are dynamically configurable. Re-check the currently deployed Worker before final API integration because the GitLab source snapshot can lag production.
