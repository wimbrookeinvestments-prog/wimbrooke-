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

test("admin branch revision polling is authenticated and avoids full-state downloads until a change", () => {
  assert.match(worker, /p===\"\/api\/pos\/revision\"&&req\.method===\"GET\"/);
  const routeStart = worker.indexOf('if(p==="/api/pos/revision"&&req.method==="GET")');
  const routeEnd = worker.indexOf('if(p==="/api/pos/state"&&req.method==="GET")', routeStart);
  assert.notEqual(routeStart, -1);
  const route = worker.slice(routeStart, routeEnd);
  assert.match(route, /sessionUser\(req,env\)/);
  assert.match(route, /u\.role!==\"admin\"/);
  assert.match(route, /updated_at/);
  assert.match(html, /wpRefreshAdminLiveState/);
  assert.match(html, /wpAdminLiveTimer=setInterval\(\(\)=>wpRefreshAdminLiveState\(\),4000\)/);
  assert.match(html, /wpSyncPending\|\|wpSyncInProgress\|\|wpSaveTimer/);
});

test("admin live refresh starts after the normal successful sign-in flow", () => {
  const loginStart = html.indexOf("async function wpEnterApp(user)");
  const loginEnd = html.indexOf("window.wpEnterApp = wpEnterApp", loginStart);
  assert.notEqual(loginStart, -1);
  const loginFlow = html.slice(loginStart, loginEnd);
  assert.match(loginFlow, /startNotificationPolling\(\);\s*startAdminLiveRefresh\(\);\s*checkNetworkStatus\(\);/);
});

test("the original POS dashboard virtual-balance and branch-sales panels remain present and in order", () => {
  const balancePanel = html.indexOf("Virtual Payment Mode Balances");
  const salesPanel = html.indexOf("Branch Sales Summary");
  const catalogue = html.indexOf('placeholder="Search stocks or services..."');
  assert.notEqual(balancePanel, -1, "Virtual Payment Mode Balances panel must remain in the POS dashboard");
  assert.notEqual(salesPanel, -1, "Branch Sales Summary panel must remain in the POS dashboard");
  assert.notEqual(catalogue, -1, "the original catalogue search must remain after the dashboard summaries");
  assert.ok(balancePanel < catalogue, "Virtual balance panel must stay above the catalogue");
  assert.ok(salesPanel < catalogue, "Branch sales panel must stay above the catalogue");
  assert.ok(Math.abs(balancePanel - salesPanel) < 12000, "Both summary panels must remain together in the original dashboard area");
  assert.match(html, /Cash\s*\/\s*Digital Sales/);
  assert.match(html, /Credit Sales/);
  assert.match(html, /"DAY", "WEEK", "MONTH", "YEAR"/);
});

test("a confirmed cashier sale advances the shared POS revision used by admin polling", () => {
  const start = worker.indexOf('if(p==="/api/cashier/sales"&&req.method==="POST")');
  const end = worker.indexOf('if(p.startsWith("/api/cashier/receipts/")', start);
  assert.notEqual(start, -1);
  assert.notEqual(end, -1);
  const route = worker.slice(start, end);
  assert.match(route, /UPDATE app_records SET payload=\?,updated_at=\?/);
  assert.match(route, /updated_at=\? WHERE record_type=\? AND record_id=\? AND updated_at=\?/);
  assert.match(route, /return json\(\{ok:true,sale,updatedAt:newStamp\}\)/);
  assert.match(route, /cashier_sale_idempotency/);
});

test("admin branch projection reads the same branch stock and wallet data written by cashier sales", () => {
  const start = worker.indexOf('if(p==="/api/pos/state"&&req.method==="GET")');
  const end = worker.indexOf('if(p==="/api/pos/state"&&req.method==="PUT")', start);
  assert.notEqual(start, -1);
  assert.notEqual(end, -1);
  const route = worker.slice(start, end);
  assert.match(route, /shared\.branchStock\?\.\[b\]/);
  assert.match(route, /shared\.branchWallets\?\.\[b\]/);
  assert.match(route, /shared\.branchWalletsByCurrency\?\.\[b\]/);
  assert.match(route, /return json\(\{state:projected,updatedAt:r\.updated_at/);
});

test("unverified electronic payments do not increase confirmed branch wallet balances", () => {
  const start = worker.indexOf('if(p==="/api/cashier/sales"&&req.method==="POST")');
  const end = worker.indexOf('if(p.startsWith("/api/cashier/receipts/")', start);
  const route = worker.slice(start, end);
  assert.match(route, /pendingElectronic&&leg\.mode!==\"CASH\"\)\{\/\* keep electronic funds out of branch balances until verified \*\//);
  assert.match(route, /paymentVerificationPending:pendingElectronic/);
  assert.match(route, /PENDING PAYMENT VERIFICATION/);
});

test("admin sales report totals normalize numeric strings before adding", () => {
  const start = html.indexOf("function renderPosTab()");
  const block = html.slice(start, start + 700);
  assert.match(block, /acc \+ Number\(s\.total \|\| 0\)/);
});

test("admin live refresh pauses while a visible modal or dialog is open", () => {
  assert.match(html, /function wpAdminHasBlockingOverlay\(\)/);
  assert.match(html, /wpAdminHasFocusedEditor\(\)\|\|wpAdminHasBlockingOverlay\(\)/);
  assert.match(html, /getClientRects\(\)\.length>0/);
});

test("first admin sign-in initializes an empty shared POS workspace when no state record exists", () => {
  const start = html.indexOf("async function wpEnterApp(user)");
  const end = html.indexOf("window.wpEnterApp = wpEnterApp", start);
  const flow = html.slice(start, end);
  assert.match(flow, /response\.status === 409 && user && user\.role === "admin"/);
  assert.match(flow, /clean\.branches = \["Hwange Branch","Victoria Falls Branch","Bulawayo Branch"\]/);
  assert.match(flow, /expectedUpdatedAt:null/);
  assert.match(flow, /Test workspace initialised/);
});

test("branch inventory is isolated and transfers never fall back to shared catalogue stock", () => {
  const transferStart = worker.indexOf('if(p==="/api/branch-transfers"&&req.method==="POST")');
  const transferEnd = worker.indexOf('if(p.startsWith("/api/branch-transfers/")&&req.method==="POST"&&(p.endsWith("/receive")', transferStart);
  assert.notEqual(transferStart, -1, "branch transfer creation route must exist");
  assert.notEqual(transferEnd, -1, "branch transfer decision route must exist");
  const transferRoute = worker.slice(transferStart, transferEnd);
  assert.ok(transferRoute.includes('stock[String(item.id)]??0'), "transfer availability must come only from the sending branch inventory");
  assert.ok(!transferRoute.includes('item.stock'), "shared catalogue stock must never be used as a branch inventory fallback");
  assert.match(worker, /branchStock\?\.\[b\]/, "POS state reads must project the selected branch stock");
  assert.match(worker, /branchStock\[branch\]=branchStock/, "POS state writes must save stock under the selected branch");
  assert.match(worker, /branchStock\[from\]=stock/, "stock transfers must deduct from the sending branch");
});

test("administrator state saves cannot erase server-recorded cashier sales", () => {
  const start = worker.indexOf('if(p==="/api/pos/state"&&req.method==="PUT")');
  const end = worker.indexOf('if(p==="/api/state"', start);
  const route = worker.slice(start, end);
  assert.match(route, /baseline=d\.baselineState/);
  assert.match(route, /next\.sales=Array\.isArray\(old\.sales\)\?old\.sales/);
  assert.match(route, /acceptBranchValue\("wallets"\)/);
  assert.match(route, /stockChanged=!current\|\|!!baseline/);
  assert.match(route, /state:responseState/);
  assert.match(html, /baselineState\}\)/);
  assert.match(html, /saved\.state && typeof saved\.state === "object"/);
});

test("admin credit sales totals include credit legs in mixed-payment receipts and preserve legacy credit receipts", () => {
  const start = html.indexOf("function renderPosTab()");
  const block = html.slice(start, start + 1400);
  assert.match(block, /payments\.filter\(p => String\(p\.mode \|\| ""\)\.toUpperCase\(\) === "CREDIT"\)/);
  assert.match(block, /payments\.length \? 0 :/);
  assert.match(block, /Number\(p\.amount \|\| 0\)/);
  assert.match(block, /Number\(s\.total \|\| 0\)/);
});

test("admin catalogue search stays usable during keystrokes and live refresh", () => {
  assert.ok(html.includes('data-wp-live-search="true"'));
  assert.ok(html.includes("state.searchQuery=this.value;render();"));
  assert.ok(html.includes("el.focus();el.setSelectionRange(p,p)"));
  assert.ok(html.includes('[data-wp-live-search="true"]'));
  assert.ok(html.includes("const localSearchQuery=state.searchQuery,localCatalogFilter=state.catalogFilter"));
  assert.ok(html.includes("next.searchQuery=localSearchQuery;next.catalogFilter=localCatalogFilter"));
  assert.ok(html.includes("if(searchHadFocus){const field=document.querySelector"));
  assert.ok(html.includes("field.setSelectionRange(caret,caret)"));
});


test("switching administrator branches resets the save baseline to the selected branch projection", () => {
  const start = html.indexOf("async function changeBranch(branch)");
  const end = html.indexOf("function toggleAdminSidebar()", start);
  assert.notEqual(start, -1);
  assert.notEqual(end, -1);
  const flow = html.slice(start, end);
  assert.match(flow, /wpStateRevision=data\.updatedAt\|\|null/);
  assert.match(flow, /wpLastSyncedState=JSON\.parse\(JSON\.stringify\(\{\.\.\.state,cart:\[\]\}\)\)/);
  assert.match(flow, /localStorage\.setItem\(STORAGE_KEY,JSON\.stringify\(\{\.\.\.state,cart:\[\]\}\)\)/);
});


test("partial branch-transfer stock refresh does not advance the full POS revision or save baseline", () => {
  const start = html.indexOf("async function wpTrRefresh(branch)");
  const end = html.indexOf("async function wpTrCreate()", start);
  assert.notEqual(start, -1);
  assert.notEqual(end, -1);
  const flow = html.slice(start, end);
  assert.match(flow, /partial stock refresh/);
  assert.doesNotMatch(flow, /wpStateRevision\s*=/);
  assert.doesNotMatch(flow, /wpLastSyncedState\s*=/);
});


test("non-admin branch projections and revision checks are locked to the assigned branch", () => {
  const revisionStart = worker.indexOf('if(p==="\/api\/pos\/revision"&&req.method==="GET")');
  const revisionEnd = worker.indexOf('if(p==="\/api\/pos\/state"&&req.method==="GET")', revisionStart);
  const stateStart = revisionEnd;
  const stateEnd = worker.indexOf('if(p==="\/api\/pos\/state"&&req.method==="PUT")', stateStart);
  assert.notEqual(revisionStart, -1);
  const revision = worker.slice(revisionStart, revisionEnd);
  const state = worker.slice(stateStart, stateEnd);
  assert.match(revision, /u\.role==="admin"\?requested:\(u\.branch\|\|""\)/);
  assert.match(revision, /u\.role!=="admin"&&branch!==String\(u\.branch\|\|""\)/);
  assert.match(state, /u\.role==="admin"\?\(branches\.includes\(requested\)/);
  assert.match(state, /!branches\.includes\(b\).*outside your assignment/);
  assert.match(state, /sales:Array\.isArray\(shared\.sales\)\?shared\.sales\.filter/);
});
