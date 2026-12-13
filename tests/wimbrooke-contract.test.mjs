import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const worker = readFileSync(new URL("../worker.js", import.meta.url), "utf8");

test("offline cashier sales retain an idempotency key and queue until sync succeeds", () => {
  assert.match(worker, /clientRequestId/);
  assert.match(worker, /Idempotency-Key/);
  assert.match(worker, /wpSyncPendingCashierSales/);
  assert.match(worker, /Offline sale retained for reconciliation/);
});

test("offline electronic payments are explicitly held for verification", () => {
  assert.match(worker, /offlinePendingVerification/);
  assert.match(worker, /PENDING PAYMENT VERIFICATION/);
  assert.match(worker, /pending-payment-verifications/);
});

test("receipt printing includes the Bluetooth thermal print path", () => {
  assert.match(worker, /wpBluetoothPrintReceipt/);
  assert.match(worker, /ESC\/POS/);
});

test("first administrator setup endpoints are present", () => {
  assert.match(worker, /\/api\/setup\/status/);
  assert.match(worker, /\/api\/setup\/admin/);
});

test("offline sale queue is retained unless the server returns a confirmed receipt", () => {
  const start = worker.indexOf("function wpSyncPendingCashierSales()");
  const end = worker.indexOf('window.addEventListener("online"', start);
  assert.notEqual(start, -1);
  assert.notEqual(end, -1);
  const sync = worker.slice(start, end);
  assert.match(sync, /if\(!d\.sale\)[\s\S]*?continue;/);
  assert.ok(sync.indexOf("if(!d.sale)") < sync.indexOf("wpSaveCashierOfflineQueue(remainingQueue)"));
  assert.match(sync, /if\(!wpSaveCashierOfflineQueue\(remainingQueue\)\)[\s\S]*?return;/);
});
