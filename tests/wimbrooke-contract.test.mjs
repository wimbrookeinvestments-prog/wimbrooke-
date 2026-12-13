import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const worker = readFileSync(new URL("../worker.js", import.meta.url), "utf8");
const htmlMatch = worker.match(/^const HTML = ("(?:\\.|[^"\\\\])*");/);
assert.ok(htmlMatch, "Worker must embed the POS HTML");
const html = JSON.parse(htmlMatch[1]);

test("offline cashier sales retain an idempotency key and queue until sync succeeds", () => {
  assert.match(html, /clientRequestId/);
  assert.match(html, /Idempotency-Key/);
  assert.match(html, /wpSyncPendingCashierSales/);
  assert.match(html, /Offline sale retained for reconciliation/);
});

test("offline electronic payments are explicitly held for verification", () => {
  assert.match(html, /offlinePendingVerification/);
  assert.match(html, /PENDING PAYMENT VERIFICATION/);
  assert.match(html, /pending-payment-verifications/);
});

test("receipt printing includes the Bluetooth thermal print path", () => {
  assert.match(html, /wpBluetoothPrintReceipt/);
  assert.ok(html.includes("ESC/POS"));
});

test("first administrator setup endpoints are present", () => {
  assert.ok(html.includes("/api/setup/status"));
  assert.ok(html.includes("/api/setup/admin"));
});

test("offline sale queue is retained unless the server returns a confirmed receipt", () => {
  const start = html.indexOf("function wpSyncPendingCashierSales()");
  const end = html.indexOf('window.addEventListener("online"', start);
  assert.notEqual(start, -1);
  assert.notEqual(end, -1);
  const sync = html.slice(start, end);
  assert.ok(sync.includes("if(!d.sale)") && sync.includes("retaining queue item") && sync.includes("continue;"));
  assert.ok(sync.indexOf("if(!d.sale)") < sync.indexOf("wpSaveCashierOfflineQueue(remainingQueue)"));
  assert.ok(sync.includes("if(!wpSaveCashierOfflineQueue(remainingQueue))") && sync.includes("queue cleanup failed") && sync.includes("return;"));
});
