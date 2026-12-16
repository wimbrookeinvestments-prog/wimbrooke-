# Cashier Receipt and Print Flow

The isolated cashier UI now builds a printable receipt from the sale snapshot using ordinary HTML and the browser print dialog. It does not call canvas `toDataURL()`, so this receipt path avoids the previous canvas serialization failure mode.

- Offline receipts are clearly marked **PROVISIONAL — NOT YET CONFIRMED BY SERVER**.
- A receipt changes to **SERVER CONFIRMED** only after the sync adapter receives a successful server sale response.
- Pending provisional receipts can be reopened and printed from the cashier's local pending list.
- The browser print dialog is opened only after the cashier presses Print.
- This is a browser print fallback, not yet a replacement for all native Bluetooth/thermal printer integrations.
- Receipt branding, legal/tax fields, paper-width options, and final server receipt numbering still need to be wired to the branch receipt settings.
- No end-to-end printer test has been run. Test Chrome Android, desktop browsers, PDF printing, and any supported installed-app print bridge separately.
