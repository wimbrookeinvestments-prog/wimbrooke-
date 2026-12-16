# Wimbrooke Next App

This directory is the new frontend application. It is intentionally separate from the legacy bundled Worker.

Development rules:
- Use synthetic data only.
- Do not configure the production Worker URL or production D1 credentials here.
- Keep UI, API calls, session state, IndexedDB and synchronization in separate modules.
- Do not implement role security only in the browser.
- Do not remove an outbox item until the server confirms the matching idempotent command.
- Do not represent an unverified offline electronic payment as verified.

The initial shell and module contracts will be added incrementally after the deployed endpoint contracts are fully reconciled.
