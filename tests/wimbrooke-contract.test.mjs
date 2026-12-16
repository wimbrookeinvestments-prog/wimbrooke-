import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const worker = readFileSync(new URL("../worker.js", import.meta.url), "utf8");
const htmlLine = worker.slice(0, worker.indexOf("\n"));
assert.ok(htmlLine.startsWith("const HTML = "), "Worker must embed the POS HTML");
const html = JSON.parse(htmlLine.slice("const HTML = ".length, -1));
const source = path => readFileSync(new URL(path, import.meta.url), "utf8");

test("offline cashier sales retain an idempotency key and queue until sync succeeds", () => {
  assert.match(html, /clientRequestId/);
  assert.match(html, /Idempotency-Key/);
  assert.match(html, /wpSyncPendingCashierSales/);
  assert.match(html, /Offline sale retained for reconciliation/);
});


test("offline cashier receipts can be reopened and print after the popup document loads", () => {
  const cashier = source("../app/src/core/cashier.js");
  const app = source("../app/src/app.js");
  assert.match(cashier, /receiptSnapshot: draft\.sale/);
  assert.match(cashier, /listProvisionalSales/);
  assert.match(app, /data-print-pending/);
  assert.match(app, /function receiptMarkup/);
  assert.match(app, /function printLastReceipt/);
  assert.doesNotMatch(app, /toDataURL\s*\(/);
  const start = app.indexOf("function printLastReceipt()");
  const end = app.indexOf("function bindCashier()", start);
  const print = app.slice(start, end);
  assert.ok(print.indexOf("printWindow.onload") < print.indexOf("printWindow.document.write"));
  assert.ok(print.includes("printWindow.document.close()"));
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

test("stock, transfer and supplier-payment drafts persist before safe idempotent submission", () => {
  const operations = source("../app/src/core/operations.js");
  assert.match(operations, /async function saveDraft/);
  assert.match(operations, /DRAFT — NEEDS ONLINE SUBMISSION/);
  assert.match(operations, /if\(!navigator\.onLine\) throw new Error/);
  assert.match(operations, /SUBMISSION OUTCOME UNKNOWN/);
  assert.ok(operations.indexOf("await save(submitting)") < operations.indexOf("response=await apiRequest(endpoint"));
  assert.match(operations, /retry will reuse the same idempotency key/);
  assert.equal((operations.match(/idempotencyKey:crypto\.randomUUID\(\)/g) || []).length, 3);
  assert.ok(operations.includes('headers:{"Idempotency-Key":idempotencyKey}'));
});

test("document numbers remain server-assigned and offline documents remain local drafts", () => {
  const documents = source("../app/src/core/documents.js");
  assert.match(documents, /status:"LOCAL DRAFT"/);
  assert.match(documents, /Connect to the internet before submitting this document/);
  assert.match(documents, /!doc\.id\|\|!doc\.number/);
  assert.match(documents, /SUBMISSION OUTCOME UNKNOWN/);
});

test("accounting journals are local drafts and require an administrator plus online confirmation", () => {
  const accounting = source("../app/src/core/accounting.js");
  assert.match(accounting, /function requireAdmin/);
  assert.match(accounting, /status:"LOCAL DRAFT"/);
  assert.match(accounting, /Connect to the internet before submitting a journal/);
  assert.ok(accounting.indexOf('await putRecord("meta",{key,userId:identity(session),drafts})') < accounting.indexOf('const response=await apiRequest("/api/admin/accounting/journals"'));
  assert.match(accounting, /SUBMISSION OUTCOME UNKNOWN/);
});

test("cashier supplier-payment drafts automatically sync with a stable idempotency key", () => {
  const payments = source("../app/src/core/orders-payments.js");
  assert.match(payments, /idempotencyKey:crypto\.randomUUID\(\)/);
  assert.match(payments, /syncSupplierPaymentDrafts/);
  assert.match(payments, /Idempotency-Key/);
  assert.match(payments, /SUBMISSION OUTCOME UNKNOWN/);
  assert.match(payments, /retry will reuse the same idempotency key/);
});


test("cashier stock requests atomically persist and replay idempotency responses", () => {
  const start = worker.indexOf('if(p==="/api/cashier/stock-requests"&&req.method==="POST"){');
  const end = worker.indexOf('if(p==="/api/admin/stock-requests"&&req.method==="GET"){', start);
  assert.notEqual(start, -1);
  assert.notEqual(end, -1);
  const route = worker.slice(start, end);
  assert.match(route, /Idempotency-Key/);
  assert.match(route, /CREATE TABLE IF NOT EXISTS api_idempotency/);
  assert.match(route, /PRIMARY KEY\(operation,staff_id,request_key\)/);
  assert.match(route, /await env\.DB\.batch\(\[env\.DB\.prepare\("INSERT INTO api_idempotency/);
  assert.match(route, /request_hash!==requestHash/);
  assert.match(route, /saved\.response_json/);
});


test("supplier payment requests atomically persist and replay idempotency responses", () => {
  const start = worker.indexOf('if(p==="/api/worker/payment-requests"&&req.method==="POST"){');
  const end = worker.indexOf('if(p.startsWith("/api/admin/vouchers/")', start);
  assert.notEqual(start, -1);
  assert.notEqual(end, -1);
  const route = worker.slice(start, end);
  assert.match(route, /Idempotency-Key/);
  assert.match(route, /supplier-payment-request/);
  assert.match(route, /INSERT INTO api_idempotency/);
  assert.match(route, /request_hash!==idemHash/);
  assert.match(route, /saved\.response_json/);
  assert.match(route, /AND EXISTS\(SELECT 1 FROM api_idempotency/);
});

test("branch transfers atomically persist and replay idempotency responses", () => {
  const start = worker.indexOf('if(p==="/api/branch-transfers"&&req.method==="POST"){');
  const end = worker.indexOf('if(p.startsWith("/api/branch-transfers/")&&req.method==="POST"&&p.endsWith("/archive"))', start);
  assert.notEqual(start, -1);
  assert.notEqual(end, -1);
  const route = worker.slice(start, end);
  assert.match(route, /Idempotency-Key/);
  assert.match(route, /branch-transfer/);
  assert.match(route, /INSERT INTO api_idempotency/);
  assert.match(route, /request_hash!==idemHash/);
  assert.match(route, /saved\.response_json/);
  assert.match(route, /AND EXISTS\(SELECT 1 FROM api_idempotency/);
});


test("idempotent operation drafts automatically sync on sign-in and reconnect", () => {
  const operations = source("../app/src/core/operations.js");
  assert.match(operations, /export async function syncOperationDrafts/);
  assert.match(operations, /SUBMISSION OUTCOME UNKNOWN/);
  assert.match(operations, /SUBMITTING — CHECK REQUIRED/);
  assert.match(operations, /Idempotency-Key/);
  assert.match(operations, /const submittingDrafts = new Set\(\)/);
  assert.match(operations, /same idempotency key/);
  const app = source("../app/src/app.js");
  assert.match(app, /async function syncOfflineOperations/);
  assert.match(app, /await syncOfflineOperations\(session\)/);
  assert.match(app, /syncSupplierPaymentDrafts/);
  assert.match(app, /window\.addEventListener\("online"/);
});

test("cashier sale idempotency rejects a reused key with changed sale details", () => {
  const start = worker.indexOf('if(p==="/api/cashier/sales"&&req.method==="POST"){');
  const endMarker = 'return json({ok:true,sale,updatedAt:newStamp});}';
  const end = worker.indexOf(endMarker, start);
  assert.notEqual(start, -1);
  assert.notEqual(end, -1);
  const route = worker.slice(start, end + endMarker.length);
  assert.match(route, /crypto\.subtle\.digest\("SHA-256"/);
  assert.match(route, /canonicalize\(requestPayload\)/);
  assert.match(route, /saved\.requestHash&&saved\.requestHash!==requestHash/);
  assert.match(route, /JSON\.stringify\(\{staffId:u\.id,requestHash,sale\}\)/);
});

test("electronic payment verification is required only for sales created offline", () => {
  const cashier = source("../app/src/core/cashier.js");
  const start = cashier.indexOf("export function createSaleDraft(");
  const end = cashier.indexOf("export async function saveProvisionalSale", start);
  assert.notEqual(start, -1);
  assert.notEqual(end, -1);
  const draft = cashier.slice(start, end);
  assert.match(draft, /const createdOffline = navigator\.onLine === false/);
  assert.match(draft, /paymentVerificationPending: createdOffline && electronicPending/);
  assert.match(draft, /\.\.\.\(createdOffline && electronicPending \? \{ offlinePendingVerification: true \} : \{\}\)/);
  assert.match(draft, /status: createdOffline && electronicPending \? "PENDING PAYMENT VERIFICATION" : "PENDING SYNC"/);
});
