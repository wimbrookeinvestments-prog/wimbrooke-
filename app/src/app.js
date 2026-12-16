import { signIn, createInitialAdmin, verifySavedSession, signOut } from "./core/session.js";
import { apiRequest } from "./core/api.js";
import { loadNotifications, markNotificationRead, syncNotificationReads } from "./core/notifications.js";
import { loadPosWorkspace, createSaleDraft, saveProvisionalSale, listProvisionalSales, syncCashierSales } from "./core/cashier.js";
import { cacheBusinessContacts, findCustomers } from "./core/contacts.js";
import { loadStockRequests, loadBranchTransfers, createStockRequestDraft, createPaymentRequestDraft, createTransferDraft, listOperationDrafts, submitOperationDraft, syncOperationDrafts } from "./core/operations.js";
import { loadOrdersAndVouchers, createPurchaseOrderDraft, createSupplierPaymentDraft, listOrderPaymentDrafts, submitSupplierPaymentDraft, syncSupplierPaymentDrafts } from "./core/orders-payments.js";
import { loadAccountingSnapshot, loadAccountingReport, listJournalDrafts, createJournalDraft, submitJournalDraft } from "./core/accounting.js";
import { loadStaffDirectory, loadStaffActivity, calculatePayroll } from "./core/staff-payroll.js";

const status = document.querySelector("#connection-status");
const form = document.querySelector("#login-form");
const setupForm = document.querySelector("#setup-form");
const setupMessage = document.querySelector("#setup-message");
const message = document.querySelector("#login-message");
const signInButton = document.querySelector("#sign-in");
const workspacePanel = document.querySelector("#workspace");
const workspaceView = document.querySelector("#workspace-view");
let currentSession = null;
let currentWorkspace = null;
let cart = [];
let lastReceipt = null;
let notificationItems = [];
let stockRequests = [];
let transferRecords = [];
let operationDrafts = [];
let orderPaymentData = {orders:[],vouchers:[],drafts:[],source:"empty",error:""};
let accountingData={snapshot:null,drafts:[],activity:[],error:"",source:"not loaded"};
let staffData={staff:[],activity:[],error:"",source:"not loaded"};
let approvalData={requests:[],transfers:[],error:""};
let payrollResult=null;
let contactRecords = {customers:[],suppliers:[],source:"empty"};

function updateConnection() {
  const online = navigator.onLine;
  status.textContent = online ? "Online · development" : "Offline · development";
  status.dataset.online = String(online);
}
function showLogin(text = "") {
  currentSession = null; currentWorkspace = null;
  workspacePanel.hidden = true; form.hidden = false; message.textContent = text;
}
function renderAdminCatalogue(items) {
 const rows=(items||[]).filter(x=>x&&x.active!==false).map(item=>`<article class="cart-line"><span><strong>${escapeHtml(item.name||"Unnamed item")}</strong><br><small>${escapeHtml(item.type||"")} · ${escapeHtml(item.uom||"each")} · Stock ${Number(item.stock||0)}</small></span><strong>${Number(item.price||0).toFixed(2)}</strong></article>`).join("")||'<p class="muted">No catalogue items in this branch snapshot.</p>';
 return `<section class="status-panel" id="admin-pos-catalogue"><div class="panel-title"><h3>POS Catalogue</h3><span class="source-tag">Selected branch</span></div><div>${rows}</div><p class="muted">Administrator catalogue view. Cashier sales remain in the assigned cashier workspace.</p></section>`;
}
function renderAdminBranchPicker(state) {
  const branches=(state.branches||[]).map(x=>typeof x==="string"?x:(x.name||x.branch||x.id)).filter(Boolean);
  const selected=state.activeBranch||currentWorkspace.user.branch||"";
  return `<section class="status-panel" id="admin-branch-picker"><div class="panel-title"><h3>Select Branch</h3><span class="source-tag">Administrator</span></div><label for="admin-selected-branch">Working branch</label><select id="admin-selected-branch"><option value="">Choose a branch</option>${branches.map(name=>`<option value="${escapeHtml(name)}" ${name===selected?"selected":""}>${escapeHtml(name)}</option>`).join("")}</select><p class="muted">Choose the branch before opening the POS catalogue and branch operations.</p></section>`;
}
function renderRoleDashboardNav(role) {
 const links=role==="admin"?[["admin-pos-catalogue","POS Catalogue"],["admin-branch-picker","Select Branch"],["accounting-panel","Accounting & Finance"],["staff-payroll-panel","Staff & Payroll"],["orders-payments-panel","Orders & Vouchers"],["contacts-panel","Customer & Supplier Records"]]:role==="manager"?[["orders-payments-panel","Orders & Vouchers"],["contacts-panel","Customer & Supplier Records"]]:role==="accountant"?[["staff-payroll-panel","Payroll"],["orders-payments-panel","Payment Vouchers"]]:[["cashier-panel","POS Catalogue"],["orders-payments-panel","Payment Requests"]];
 return `<nav class="dashboard-nav" aria-label="Workspace sections"><strong>${escapeHtml(role)} dashboard</strong><div>${links.map(([id,label])=>`<a href="#${id}">${label}</a>`).join("")}</div></nav>`;
}

function renderApprovals(user){
 const role=user.role,showStock=["admin","manager"].includes(role),showTransfers=["admin","accountant"].includes(role);
 if(!showStock&&!showTransfers)return "";
 const reqRows=(approvalData.requests||[]).map(x=>'<article class="cart-line"><span><strong>'+escapeHtml(x.item_name||"Stock request")+'</strong><br><small>'+escapeHtml(x.quantity)+' '+escapeHtml(x.unit)+' · '+escapeHtml(x.branch)+' · '+escapeHtml(x.status)+' · '+escapeHtml(x.requested_by_name||"")+'</small><br><small>'+escapeHtml(x.reason||"")+'</small></span>'+(String(x.status).toUpperCase()==="PENDING"?'<span><button type="button" data-stock-decision="APPROVED" data-stock-id="'+escapeHtml(x.id)+'">Approve</button><button type="button" data-stock-decision="REJECTED" data-stock-id="'+escapeHtml(x.id)+'">Reject</button></span>':'')+'</article>').join("")||'<p class="muted">No stock requests found.</p>';
 const transferRows=(approvalData.transfers||[]).filter(x=>String(x.status).toUpperCase()==="IN_TRANSIT").map(x=>'<article class="cart-line"><span><strong>'+escapeHtml(x.id)+'</strong><br><small>'+escapeHtml(x.from_branch)+' → '+escapeHtml(x.to_branch)+' · '+escapeHtml(x.status)+'</small><br><small>'+escapeHtml((x.lines||[]).map(v=>v.name+" × "+v.quantity).join(", "))+'</small></span>'+(showTransfers&&(role==="admin"||String(user.branch||"")===String(x.to_branch||""))?'<span><button type="button" data-transfer-action="receive" data-transfer-id="'+escapeHtml(x.id)+'">Receive</button><button type="button" data-transfer-action="reject" data-transfer-id="'+escapeHtml(x.id)+'">Reject</button></span>':'')+'</article>').join("")||'<p class="muted">No transfers awaiting receiving-branch processing.</p>';
 const canCreateTransfer=["admin","manager"].includes(role);
 const sourceBranch=role==="admin"?(currentWorkspace?.state?.activeBranch||""):String(user.branch||"");
 const branches=(currentWorkspace?.state?.branches||[]).map(x=>typeof x==="string"?x:(x.name||x.branch||x.id)).filter(Boolean);
 const transferItems=(currentWorkspace?.state?.items||[]).filter(x=>x&&x.active!==false&&String(x.type||"").toUpperCase()!=="SERVICE");
 const managementDrafts=operationDrafts.filter(x=>x.kind==="branch-transfer");
 const managementDraftRows=managementDrafts.map(x=>'<article class="cart-line"><span><strong>'+escapeHtml(x.payload?.fromBranch)+' → '+escapeHtml(x.payload?.toBranch)+'</strong><br><small>'+escapeHtml(x.status)+' · '+escapeHtml((x.payload?.lines||[]).map(v=>v.itemId+" × "+v.quantity).join(", "))+'</small></span><button type="button" data-submit-management-transfer="'+escapeHtml(x.id)+'" '+(navigator.onLine&&x.status==="DRAFT — NEEDS ONLINE SUBMISSION"?"":"disabled")+'>Submit online</button></article>').join("")||'<p class="muted">No management transfer drafts.</p>';
 const transferComposer=canCreateTransfer?'<h4>Prepare branch transfer</h4><form id="management-transfer-form"><label for="management-transfer-from">Sending branch</label><input id="management-transfer-from" value="'+escapeHtml(sourceBranch)+'" readonly required><label for="management-transfer-to">Receiving branch</label><select id="management-transfer-to" required><option value="">Choose destination</option>'+branches.filter(x=>x!==sourceBranch).map(x=>'<option value="'+escapeHtml(x)+'">'+escapeHtml(x)+'</option>').join("")+'</select><label for="management-transfer-item">Catalogue item</label><select id="management-transfer-item" required><option value="">Choose item</option>'+transferItems.map(x=>'<option value="'+escapeHtml(x.id)+'">'+escapeHtml(x.name||x.id)+'</option>').join("")+'</select><label for="management-transfer-quantity">Quantity</label><input id="management-transfer-quantity" type="number" min="0.01" step="0.01" required><button type="submit">Save transfer draft</button></form><h4>Management transfer drafts</h4><div>'+managementDraftRows+'</div>':"";
 return '<section class="status-panel" id="approvals-panel"><div class="panel-title"><h3>Branch approvals</h3><button type="button" class="secondary" id="refresh-approvals">Refresh</button></div>'+transferComposer+ (approvalData.error?'<p class="message">'+escapeHtml(approvalData.error)+'</p>':'')+(showStock?'<h4>Stock requests</h4><div>'+reqRows+'</div>':'')+(showTransfers?'<h4>Transfers awaiting receipt</h4><div>'+transferRows+'</div>':'')+'<p class="muted">Managers handle stock requests for their assigned branch. Accountants may receive or reject transfers only for their assigned receiving branch. Administrators can process transfers across branches.</p></section>';
}
async function refreshApprovals(){
 operationDrafts=await listOperationDrafts(currentSession).catch(()=>operationDrafts);
 const role=currentSession.user.role,branch=currentWorkspace?.state?.activeBranch||currentSession.user.branch||"";
 const headers={Authorization:"Bearer "+currentSession.token};
 const tasks=[fetch("/api/branch-transfers",{headers}).then(async r=>{const d=await r.json().catch(()=>({}));if(!r.ok)throw Error(d.error||"Could not load transfers.");return d.transfers||[];})];
 if(["admin","manager"].includes(role))tasks.push(fetch("/api/admin/stock-requests?branch="+encodeURIComponent(branch),{headers}).then(async r=>{const d=await r.json().catch(()=>({}));if(!r.ok)throw Error(d.error||"Could not load stock requests.");return d.requests||[];}));
 const results=await Promise.allSettled(tasks);
 const transfers=results[0].status==="fulfilled"?results[0].value:approvalData.transfers;
 const requests=tasks.length>1?(results[1].status==="fulfilled"?results[1].value:approvalData.requests):approvalData.requests;
 const errors=results.filter(x=>x.status==="rejected").map(x=>x.reason?.message||"Approval data unavailable.");
 approvalData={requests,transfers,error:errors.join(" · ")};
 const panel=document.querySelector("#approvals-panel");if(panel){panel.outerHTML=renderApprovals(currentSession.user);bindApprovals();}
}
function bindApprovals(){
 document.querySelector("#management-transfer-form")?.addEventListener("submit",async event=>{event.preventDefault();try{const fromBranch=document.querySelector("#management-transfer-from").value,toBranch=document.querySelector("#management-transfer-to").value,itemId=document.querySelector("#management-transfer-item").value,quantity=document.querySelector("#management-transfer-quantity").value;if(!fromBranch)throw Error("Select the administrator's sending branch first.");await createTransferDraft(currentSession,{fromBranch,toBranch,lines:[{itemId,quantity}]});operationDrafts=await listOperationDrafts(currentSession);renderWorkspace();alert("Transfer draft saved on this device. Stock has not moved; submit it online when ready.");}catch(e){alert(e.message||"Could not save transfer draft.");}});
 document.querySelectorAll("[data-submit-management-transfer]").forEach(button=>button.addEventListener("click",async()=>{button.disabled=true;try{const result=await submitOperationDraft(currentSession,button.dataset.submitManagementTransfer);operationDrafts=await listOperationDrafts(currentSession);transferRecords=(await loadBranchTransfers(currentSession)).items;await refreshApprovals();alert("Transfer submitted: "+result.transfer.id+". Stock is reserved at the sending branch and awaits receiving-branch confirmation.");}catch(e){alert(e.message||"Transfer submission needs review. Do not retry an uncertain submission.");button.disabled=false;}}));
 document.querySelector("#refresh-approvals")?.addEventListener("click",()=>refreshApprovals().catch(e=>alert(e.message)));
 document.querySelectorAll("[data-stock-decision]").forEach(btn=>btn.addEventListener("click",async()=>{const note=prompt("Optional management note:")||"";try{const r=await fetch("/api/admin/stock-requests/"+encodeURIComponent(btn.dataset.stockId),{method:"PATCH",headers:{"Content-Type":"application/json",Authorization:"Bearer "+currentSession.token},body:JSON.stringify({status:btn.dataset.stockDecision,managementNote:note})});const d=await r.json().catch(()=>({}));if(!r.ok)throw Error(d.error||"Stock request update failed.");await refreshApprovals();}catch(e){alert(e.message);}}));
 document.querySelectorAll("[data-transfer-action]").forEach(btn=>btn.addEventListener("click",async()=>{let body={};if(btn.dataset.transferAction==="reject"){const reason=prompt("Enter the reason for rejecting this transfer:");if(reason===null)return;if(!reason.trim()||reason.trim().length>500)return alert("A rejection reason of 1–500 characters is required.");body.reason=reason.trim();}if(!confirm(btn.dataset.transferAction==="receive"?"Confirm that this stock has arrived at the receiving branch?":"Reject this transfer and return its stock to the sending branch?"))return;try{const r=await fetch("/api/branch-transfers/"+encodeURIComponent(btn.dataset.transferId)+"/"+btn.dataset.transferAction,{method:"POST",headers:{"Content-Type":"application/json",Authorization:"Bearer "+currentSession.token},body:JSON.stringify(body)});const d=await r.json().catch(()=>({}));if(!r.ok)throw Error(d.error||"Transfer action failed.");await refreshApprovals();}catch(e){alert(e.message);}}));
}

function renderWorkspace() {
  const user = currentSession.user;
  const adminBranchPicker = user.role === "admin" ? renderAdminBranchPicker(currentWorkspace.state) : "";
  const dashboardNav = renderRoleDashboardNav(user.role);
  const isCashier = user.role === "worker";
  const items = currentWorkspace.state.items || [];
  workspaceView.innerHTML = `
    <div class="workspace-heading"><div><span class="eyebrow">SIGNED-IN WORKSPACE</span><h2>${escapeHtml(user.fullName || user.username)}</h2>
    <p class="muted">${escapeHtml(user.role)} · ${escapeHtml(user.branch || currentWorkspace.state.activeBranch || "Branch selection required")}</p></div>
    <span class="source-tag">${currentWorkspace.source === "device" ? "Saved on this device" : "Server data"}</span></div>
    ${adminBranchPicker}
    ${dashboardNav}
    ${user.role==="admin" ? renderAdminCatalogue(items) : ""}
    ${renderNotifications()}
    ${renderBusinessContacts()}
    ${renderOrdersPayments(user, currentWorkspace.state)}
    ${renderAccounting(user)}
    ${renderStaffAndPayroll(user)}
    ${renderApprovals(user)}
    ${isCashier ? renderCashier(items) + renderOfflineOperations(items, currentWorkspace.state) : ""}
    <button id="sign-out" class="secondary" type="button">Sign out</button>`;
  bindNotifications();
  document.querySelector("#admin-selected-branch")?.addEventListener("change", async event => { const branch=event.target.value; if(!branch)return; try { currentWorkspace=await loadPosWorkspace(currentSession,branch); contactRecords=await cacheBusinessContacts(currentSession,currentWorkspace); orderPaymentData={...orderPaymentData,source:"loading"}; renderWorkspace(); await refreshOrdersPayments(); await refreshManagementPanels(); await refreshApprovals().catch(error=>{approvalData.error=error.message||"Approval data unavailable.";renderWorkspace();}); } catch(error){alert(error.message||"Could not load selected branch.");} });
  bindBusinessContacts();
  bindOrdersPayments();
  bindAccounting();
  bindStaffAndPayroll();
  bindApprovals();
  if (isCashier) { bindCashier(); bindOfflineOperations(); }
  document.querySelector("#sign-out").addEventListener("click", async () => {
    if ((await listProvisionalSales(currentWorkspace)).length) { alert("There are provisional sales waiting to sync. Reconnect and sync them before signing out."); return; }
    await signOut(); showLogin("You have signed out.");
  });
}
function renderBusinessContacts() {
  const customers=findCustomers(contactRecords.customers,document.querySelector("#customer-search")?.value||"");
  const suppliers=contactRecords.suppliers||[];
  const customerRows=customers.length?customers.map(row=>`<article class="cart-line"><span><strong>${escapeHtml(row.name||"Unnamed customer")}</strong><br><small class="muted">${escapeHtml(row.phone||row.email||row.id||"No contact details")}</small></span></article>`).join(""):'<p class="muted">No customer records are cached for this branch yet.</p>';
  const supplierContent=suppliers.length?suppliers.slice(0,50).map(row=>`<article class="cart-line"><span><strong>${escapeHtml(row.name||row.company||"Unnamed supplier")}</strong><br><small class="muted">${escapeHtml(row.phone||row.email||row.id||"No contact details")}</small></span></article>`).join(""):'<p class="muted">Supplier records are not provided to this cashier account. An authorised management role is required to access the supplier directory.</p>';
  return `<section class="status-panel contacts-panel" id="contacts-panel"><div class="panel-title"><h3>Customer & supplier records</h3><span class="source-tag">${contactRecords.source==="device"?"Device cache":"Cached workspace"}</span></div>
    <label for="customer-search">Find customer</label><input id="customer-search" placeholder="Search name, phone or ID" autocomplete="off">
    <div id="customer-record-list">${customerRows}</div>
    <details><summary>Supplier directory</summary><div>${supplierContent}</div></details>
    <p class="muted">Records are read-only here. Customer details entered during an offline sale sync with that sale and are added by the server. Supplier changes require an authorised online management workflow.</p>
  </section>`;
}
function bindBusinessContacts() {
  document.querySelector("#customer-search")?.addEventListener("input", event => {
    const rows=findCustomers(contactRecords.customers,event.target.value);
    document.querySelector("#customer-record-list").innerHTML=rows.length?rows.map(row=>`<article class="cart-line"><span><strong>${escapeHtml(row.name||"Unnamed customer")}</strong><br><small class="muted">${escapeHtml(row.phone||row.email||row.id||"No contact details")}</small></span></article>`).join(""):'<p class="muted">No matching customers.</p>';
  });
}
async function refreshContactRecords() {
  if(!currentSession || !navigator.onLine) return;
  currentWorkspace=await loadPosWorkspace(currentSession);
  contactRecords=await cacheBusinessContacts(currentSession,currentWorkspace);
  const panel=document.querySelector(".contacts-panel");
  if(panel){panel.outerHTML=renderBusinessContacts();bindBusinessContacts();}
}
function renderOrdersPayments(user,state) {
  const role=user.role, canOrder=["admin","manager"].includes(role), canPay=["admin","manager"].includes(role);
  const orders=(orderPaymentData.orders||[]).slice(0,12).map(x=>`<article class="cart-line"><span><strong>${escapeHtml(x.supplier||"Purchase order")} · ${escapeHtml(x.id)}</strong><br><small>${escapeHtml(x.item||"Multiple items")} · ${escapeHtml(x.qty||"")} · ${escapeHtml(x.status)}</small></span><strong>${Number(x.total||0).toFixed(2)}</strong></article>`).join("")||'<p class="muted">No purchase orders in the saved register.</p>';
  const vouchers=(orderPaymentData.vouchers||[]).slice(0,12).map(x=>`<article class="cart-line"><span><strong>${escapeHtml(x.payee||"Payment voucher")} · ${escapeHtml(x.id)}</strong><br><small>${escapeHtml(x.status)} · ${escapeHtml(x.mode)} · ${escapeHtml(x.reference)}</small></span><strong>${escapeHtml(x.currency)} ${Number(x.amount||0).toFixed(2)}</strong></article>`).join("")||'<p class="muted">No payment vouchers in the saved register.</p>';
  const drafts=(orderPaymentData.drafts||[]).map(x=>`<article class="cart-line"><span><strong>${escapeHtml(x.supplier||x.payee)}</strong><br><small>${escapeHtml(x.status)} · ${escapeHtml(x.createdAt)}</small></span><strong>${Number(x.total||x.amount||0).toFixed(2)}</strong>${role==="worker"&&x.kind!=="purchase-order"&&x.status==="LOCAL DRAFT"?`<button type="button" data-submit-voucher="${escapeHtml(x.id)}" ${navigator.onLine?"":"disabled"}>Submit online</button>`:""}</article>`).join("")||'<p class="muted">No local order or payment drafts.</p>';
  return `<section class="status-panel" id="orders-payments-panel"><div class="panel-title"><h3>Orders & payment vouchers</h3><span class="source-tag">${escapeHtml(orderPaymentData.source)}</span></div>
  ${orderPaymentData.error?`<p class="message">${escapeHtml(orderPaymentData.error)}</p>`:""}
  <h4>Purchase orders</h4><div>${orders}</div><h4>Payment vouchers</h4><div>${vouchers}</div>
  ${canOrder?`<details><summary>Prepare offline purchase order</summary><form id="purchase-order-draft-form">
  <label for="po-supplier">Supplier</label><input id="po-supplier" required maxlength="160">
  <label for="po-item">Item description</label><input id="po-item" required maxlength="180">
  <label for="po-qty">Quantity</label><input id="po-qty" type="number" min="0.01" step="0.01" required>
  <label for="po-uom">Unit</label><input id="po-uom" value="each" maxlength="30">
  <label for="po-cost">Unit cost</label><input id="po-cost" type="number" min="0" step="0.01" required>
  <button type="submit">Save purchase order draft</button></form></details>`:""}
  ${canPay?`<details><summary>Prepare supplier payment request</summary><form id="voucher-draft-form">
  <label for="voucher-payee">Supplier / payee</label><input id="voucher-payee" required maxlength="160">
  <label for="voucher-amount">Amount</label><input id="voucher-amount" type="number" min="0.01" step="0.01" required>
  <label for="voucher-currency">Currency</label><select id="voucher-currency"><option>USD</option><option>ZWG</option></select>
  <label for="voucher-mode">Requested method</label><select id="voucher-mode"><option>CASH</option><option>BANK / SWIPE</option><option>ECOCASH</option></select>
  <label for="voucher-reference">Reference</label><input id="voucher-reference" maxlength="100">
  <label for="voucher-note">Note</label><input id="voucher-note" maxlength="500">
  <button type="submit">Save payment draft</button></form></details>`:""}
  <h4>Saved local drafts</h4><div>${drafts}</div>
  <button type="button" class="secondary" id="refresh-orders-payments">Refresh register</button>
  <p class="muted">Offline drafts are not orders, approved vouchers or completed payments. Server confirmation is required for every official status change.</p></section>`;
}
async function refreshOrdersPayments() {
  try { const data=await loadOrdersAndVouchers(currentSession,currentWorkspace?.state?.activeBranch); orderPaymentData={...data,drafts:await listOrderPaymentDrafts(currentSession,data.branch),error:""}; }
  catch(e) { orderPaymentData={...orderPaymentData,source:"saved snapshot",drafts:await listOrderPaymentDrafts(currentSession,currentWorkspace?.state?.activeBranch).catch(()=>[]),error:e.message||"Could not load order and voucher register."}; }
  const panel=document.querySelector("#orders-payments-panel"); if(panel){panel.outerHTML=renderOrdersPayments(currentSession.user,currentWorkspace.state);bindOrdersPayments();}
}
function bindOrdersPayments() {
  document.querySelector("#purchase-order-draft-form")?.addEventListener("submit",async e=>{e.preventDefault();try{
    await createPurchaseOrderDraft(currentSession,{supplier:document.querySelector("#po-supplier").value,lines:[{item:document.querySelector("#po-item").value,qty:document.querySelector("#po-qty").value,uom:document.querySelector("#po-uom").value,unitCost:document.querySelector("#po-cost").value}]},currentWorkspace.state.activeBranch);
    await refreshOrdersPayments();alert("Purchase order saved locally. It has not been submitted or approved.");
  }catch(err){alert(err.message||"Could not save purchase order draft.");}});
  document.querySelector("#voucher-draft-form")?.addEventListener("submit",async e=>{e.preventDefault();try{
    await createSupplierPaymentDraft(currentSession,{payee:document.querySelector("#voucher-payee").value,amount:document.querySelector("#voucher-amount").value,currency:document.querySelector("#voucher-currency").value,mode:document.querySelector("#voucher-mode").value,reference:document.querySelector("#voucher-reference").value,note:document.querySelector("#voucher-note").value},currentWorkspace.state.activeBranch);
    await refreshOrdersPayments();alert("Payment request saved locally. No payment has been authorised or made.");
  }catch(err){alert(err.message||"Could not save payment draft.");}});
  document.querySelectorAll("[data-submit-voucher]").forEach(btn=>btn.addEventListener("click",async()=>{btn.disabled=true;try{const voucher=await submitSupplierPaymentDraft(currentSession,btn.dataset.submitVoucher,currentWorkspace.state.activeBranch);await refreshOrdersPayments();alert("Payment request sent for authorisation: "+voucher.id);}catch(err){alert(err.message||"Submission outcome must be checked with management. Do not retry an uncertain request.");}}));
  document.querySelector("#refresh-orders-payments")?.addEventListener("click",refreshOrdersPayments);
}
async function refreshManagementPanels() {
  const role=currentSession?.user?.role;
  if(role==="admin"){
    const results=await Promise.allSettled([
      loadAccountingSnapshot(currentSession,currentWorkspace?.state?.activeBranch||"ALL"),
      loadStaffDirectory(currentSession),
      listJournalDrafts(currentSession),
      loadStaffActivity(currentSession).catch(()=>[])
    ]);
    if(results[0].status==="fulfilled"){const snapshot=results[0].value;accountingData={...accountingData,snapshot,source:snapshot.source,error:""};}
    else accountingData={...accountingData,error:results[0].reason?.message||"Accounting unavailable."};
    if(results[1].status==="fulfilled"){const staff=results[1].value;staffData={...staffData,staff:staff.staff,source:staff.source,error:""};}
    else staffData={...staffData,error:results[1].reason?.message||"Staff directory unavailable."};
    if(results[2].status==="fulfilled")accountingData={...accountingData,drafts:results[2].value};
    if(results[3].status==="fulfilled")staffData={...staffData,activity:results[3].value};
  } else if(["accountant","manager"].includes(role)){
    payrollResult=null;
  }
  renderWorkspace();
}
function renderAccounting(user){
 if(user.role!=="admin") return "";
 const snap=accountingData.snapshot;
 const accounts=(snap?.accounts||[]).slice(0,30).map(a=>`<article class="cart-line"><span><strong>${escapeHtml(a.code)} · ${escapeHtml(a.name)}</strong><br><small>${escapeHtml(a.account_type)} · ${a.is_active?"Active":"Inactive"}</small></span></article>`).join("")||'<p class="muted">Load the accounting snapshot while online.</p>';
 const journals=(snap?.journals||[]).slice(0,20).map(j=>`<article class="cart-line"><span><strong>${escapeHtml(j.entry_no)} · ${escapeHtml(j.description)}</strong><br><small>${escapeHtml(j.entry_date)} · ${escapeHtml(j.branch)} · ${escapeHtml(j.status)}</small></span><strong>${Number(j.total_debit||0).toFixed(2)}</strong></article>`).join("")||'<p class="muted">No journal entries in this snapshot.</p>';
 const drafts=accountingData.drafts.map(d=>`<article class="cart-line"><span><strong>${escapeHtml(d.description)}</strong><br><small>${escapeHtml(d.status)} · ${escapeHtml(d.branch)} · ${escapeHtml(d.createdAt)}</small></span><strong>${Number(d.debit||0).toFixed(2)}</strong>${d.status==="LOCAL DRAFT"?`<button type="button" data-submit-journal="${escapeHtml(d.id)}" ${navigator.onLine?"":"disabled"}>Submit online</button>`:""}</article>`).join("")||'<p class="muted">No local journal drafts.</p>';
 return `<section class="status-panel" id="accounting-panel"><div class="panel-title"><h3>Administrator · Accounting & Finance</h3><span class="source-tag">${escapeHtml(accountingData.source)}</span></div>${accountingData.error?`<p class="message">${escapeHtml(accountingData.error)}</p>`:""}
 <div class="workspace-heading"><span>${snap?.summary?.accountCount||0} accounts · ${snap?.summary?.postedCount||0} posted journals</span><button type="button" class="secondary" id="refresh-accounting">Refresh accounting</button></div>
 <h4>Chart of accounts</h4><div>${accounts}</div><h4>Recent journals</h4><div>${journals}</div><h4>Local journal drafts</h4><div>${drafts}</div>
 <details><summary>Load saved-period financial report</summary><form id="accounting-report-form"><label for="report-from">From</label><input id="report-from" type="date" required><label for="report-to">To</label><input id="report-to" type="date" required><button type="submit">Load report</button></form><div id="accounting-report-result" class="muted"></div></details>
 <p class="muted">Offline accounting is read-only for official balances. Journal drafts are not posted until confirmed by the server.</p></section>`;
}
function renderStaffRow(x,user){return '<article class="cart-line"><span><strong>'+escapeHtml(x.fullName||x.username)+'</strong><br><small>'+escapeHtml(x.username)+' · '+escapeHtml(x.role)+' · '+escapeHtml(x.branch||'All branches')+' · '+(x.active?'Active':'Inactive')+'</small></span><span><button type="button" data-reset-staff="'+escapeHtml(x.id)+'">Change password</button>'+(String(x.id)!==String(user.id)?'<button type="button" data-delete-staff="'+escapeHtml(x.id)+'">Permanently delete</button>':'')+'</span></article>';}
function renderStaffAndPayroll(user){
 const role=user.role, staffAllowed=role==="admin", payrollAllowed=["admin","manager","accountant"].includes(role);
 if(!staffAllowed&&!payrollAllowed) return "";
 const staff=(staffData.staff||[]).map(x=>renderStaffRow(x,user)).join("")||"<p class=\"muted\">Staff directory is available to administrators.</p>";
 const employees=Array.isArray(currentWorkspace?.state?.employees)?currentWorkspace.state.employees:[];
 const employeeOptions=employees.map((e,i)=>`<option value="${i}">${escapeHtml(e.name||e.fullName||e.employeeName||"Staff member")}</option>`).join("");
 const result=payrollResult?`<div class="status-panel"><strong>Estimated payroll calculation</strong><p>Basic: ${payrollResult.basic.toFixed(2)} · Overtime: ${payrollResult.overtime.toFixed(2)} · Gross: ${payrollResult.gross.toFixed(2)}</p><p>Deductions: ${payrollResult.deductions.toFixed(2)} · <strong>Net: ${payrollResult.net.toFixed(2)}</strong></p><small>Calculation only; not saved or submitted.</small></div>`:"";
 return `<section class="status-panel" id="staff-payroll-panel"><div class="panel-title"><h3>Staff & Payroll</h3><span class="source-tag">${staffAllowed?escapeHtml(staffData.source):"Branch payroll view"}</span></div>
 ${staffAllowed?`<p class="message">${escapeHtml(staffData.error||"")}</p><form id="create-staff-form"><h4>Create staff account</h4><label for="new-staff-name">Full name</label><input id="new-staff-name" required minlength="2" maxlength="100"><label for="new-staff-username">Username</label><input id="new-staff-username" required minlength="3" maxlength="32" pattern="[a-zA-Z0-9._-]+"><label for="new-staff-email">Email (optional)</label><input id="new-staff-email" type="email" maxlength="254"><label for="new-staff-role">Role</label><select id="new-staff-role"><option value="worker">Cashier</option><option value="manager">Manager</option><option value="accountant">Accountant</option><option value="admin">Administrator</option></select><label for="new-staff-branch">Assigned branch</label><select id="new-staff-branch" required><option value="">Choose branch</option>${(currentWorkspace?.state?.branches||[]).map(x=>`<option value="${escapeHtml(x)}">${escapeHtml(x)}</option>`).join("")}</select><label for="new-staff-password">Temporary password (minimum 8 characters)</label><input id="new-staff-password" type="password" required minlength="8" maxlength="4096" autocomplete="new-password"><button type="submit">Create account</button><p class="muted">Share the temporary password securely. The new staff member should change it after signing in.</p></form><button type="button" class="secondary" id="refresh-staff">Refresh staff directory</button><h4>Staff directory</h4><div>${staff}</div><h4>Recent staff activity</h4><div>${(staffData.activity||[]).slice(0,10).map(a=>`<article class="cart-line"><span><strong>${escapeHtml(a.action||a.event||"Activity")}</strong><br><small>${escapeHtml(a.created_at||a.createdAt||"")} · ${escapeHtml(a.branch||"")}</small></span></article>`).join("")||'<p class="muted">Activity is available when online.</p>'}</div>`:""}
 ${payrollAllowed?`<h4>Payroll calculator</h4><form id="payroll-calculator-form"><label for="payroll-employee">Employee (from branch snapshot)</label><select id="payroll-employee"><option value="">Manual calculation</option>${employeeOptions}</select>
 <label for="payroll-basic">Basic salary</label><input id="payroll-basic" type="number" min="0" step="0.01" value="0" required>
 <label for="payroll-ot15">Overtime hours (6.50 rate)</label><input id="payroll-ot15" type="number" min="0" step="0.01" value="0">
 <label for="payroll-ot20">Overtime hours (9.00 rate)</label><input id="payroll-ot20" type="number" min="0" step="0.01" value="0">
 <label for="payroll-bonus">Bonus</label><input id="payroll-bonus" type="number" min="0" step="0.01" value="0">
 <label for="payroll-cashin">Cash in</label><input id="payroll-cashin" type="number" min="0" step="0.01" value="0">
 <label for="payroll-paye">PAYE</label><input id="payroll-paye" type="number" min="0" step="0.01" value="0">
 <label for="payroll-nssa">NSSA</label><input id="payroll-nssa" type="number" min="0" step="0.01" value="0">
 <label for="payroll-medical">Medical aid</label><input id="payroll-medical" type="number" min="0" step="0.01" value="0">
 <label for="payroll-funeral">Funeral policy</label><input id="payroll-funeral" type="number" min="0" step="0.01" value="0">
 <button type="submit">Calculate payroll</button></form>${result}<p class="muted">Payroll values are not stored or submitted from this screen. Accountant access is read/calculation only; existing API does not permit accountant payroll writes.</p>`:""}
 </section>`;
}
function bindAccounting(){
 document.querySelector("#refresh-accounting")?.addEventListener("click",async()=>{try{accountingData.snapshot=await loadAccountingSnapshot(currentSession,currentWorkspace?.state?.activeBranch||"ALL");accountingData.drafts=await listJournalDrafts(currentSession);accountingData.source=accountingData.snapshot.source;accountingData.error="";renderWorkspace();}catch(e){alert(e.message);}});
 document.querySelectorAll("[data-submit-journal]").forEach(btn=>btn.addEventListener("click",async()=>{btn.disabled=true;try{const result=await submitJournalDraft(currentSession,btn.dataset.submitJournal);accountingData.drafts=await listJournalDrafts(currentSession);alert("Journal confirmed: "+result.entryNo);renderWorkspace();}catch(e){alert(e.message||"Journal submission needs review.");}}));
 document.querySelector("#accounting-report-form")?.addEventListener("submit",async e=>{e.preventDefault();const out=document.querySelector("#accounting-report-result");try{const report=await loadAccountingReport(currentSession,{branch:currentWorkspace?.state?.activeBranch||"ALL",from:document.querySelector("#report-from").value,to:document.querySelector("#report-to").value});out.textContent=JSON.stringify(report).slice(0,4000);}catch(err){out.textContent=err.message;}});
}
function bindStaffAndPayroll(){
 document.querySelector("#create-staff-form")?.addEventListener("submit",async event=>{event.preventDefault();const button=event.currentTarget.querySelector("button[type=submit]");button.disabled=true;const password=document.querySelector("#new-staff-password").value;try{if(password.length<8||password.length>4096)throw Error("Password must contain 8–4096 characters.");const payload={fullName:document.querySelector("#new-staff-name").value.trim(),username:document.querySelector("#new-staff-username").value.trim().toLowerCase(),email:document.querySelector("#new-staff-email").value.trim(),role:document.querySelector("#new-staff-role").value,branch:document.querySelector("#new-staff-branch").value,password};if(!payload.branch)throw Error("Choose the staff member’s assigned branch.");const response=await fetch("/api/admin/staff",{method:"POST",headers:{"Content-Type":"application/json",Authorization:"Bearer "+currentSession.token},body:JSON.stringify(payload)});const data=await response.json().catch(()=>({}));if(!response.ok)throw Error(data.error||"Could not create staff account.");const fresh=await loadStaffDirectory(currentSession);staffData={...staffData,staff:fresh.staff,source:fresh.source,error:""};renderWorkspace();alert("Account created for "+payload.fullName+". Give the temporary password to the staff member securely.");}catch(error){alert(error.message||"Account creation failed.");button.disabled=false;}});
 document.querySelectorAll('[data-reset-staff]').forEach(button=>button.addEventListener('click',async()=>{const password=prompt('New password (8–4096 characters):');if(password===null)return;if(password.length<8||password.length>4096)return alert('Password length is invalid.');const confirmPassword=prompt('Confirm new password:');if(confirmPassword===null)return;if(password!==confirmPassword)return alert('Passwords do not match.');try{const r=await fetch('/api/admin/staff/'+encodeURIComponent(button.dataset.resetStaff),{method:'PUT',headers:{'Content-Type':'application/json',Authorization:'Bearer '+currentSession.token},body:JSON.stringify({password})});const d=await r.json().catch(()=>({}));if(!r.ok)throw Error(d.error||'Password update failed.');alert('Password updated.');}catch(e){alert(e.message);}}));
 document.querySelectorAll('[data-delete-staff]').forEach(button=>button.addEventListener('click',async()=>{const person=staffData.staff.find(x=>String(x.id)===String(button.dataset.deleteStaff));if(!person||!confirm('Permanently delete '+(person.fullName||person.username)+' login? Sessions are revoked; historical records are retained.'))return;try{const r=await fetch('/api/admin/staff/'+encodeURIComponent(button.dataset.deleteStaff),{method:'DELETE',headers:{Authorization:'Bearer '+currentSession.token}});const d=await r.json().catch(()=>({}));if(!r.ok)throw Error(d.error||'Delete failed.');const fresh=await loadStaffDirectory(currentSession);staffData={...staffData,staff:fresh.staff,source:fresh.source};renderWorkspace();alert('Staff login permanently deleted.');}catch(e){alert(e.message);}}));

 document.querySelector("#refresh-staff")?.addEventListener("click",async()=>{try{const [directory,activity]=await Promise.all([loadStaffDirectory(currentSession),loadStaffActivity(currentSession).catch(()=>[])]);staffData={staff:directory.staff,activity,source:directory.source,error:""};renderWorkspace();}catch(e){alert(e.message);}});
 document.querySelector("#payroll-calculator-form")?.addEventListener("submit",e=>{e.preventDefault();try{const v=id=>Number(document.querySelector("#"+id).value||0);payrollResult=calculatePayroll({basicSalary:v("payroll-basic"),ot15Hours:v("payroll-ot15"),ot20Hours:v("payroll-ot20"),bonus:v("payroll-bonus"),cashIn:v("payroll-cashin"),paye:v("payroll-paye"),nssa:v("payroll-nssa"),medicalAid:v("payroll-medical"),funeralPolicy:v("payroll-funeral")});renderWorkspace();}catch(err){alert(err.message);}});
}
function renderNotifications() {
  const unread = notificationItems.filter(item => item && !item.is_read).length;
  return `<section class="status-panel notification-panel">
    <div class="panel-title"><h3>Notifications</h3><span class="source-tag">${unread} unread</span></div>
    <div id="notification-list">${notificationItems.length ? notificationItems.slice(0, 20).map(item => `
      <article class="cart-line"><span><strong>${escapeHtml(item.title || "Notification")}</strong><br>${escapeHtml(item.message || "")}<br><small class="muted">${escapeHtml(item.created_at || item.createdAt || "")}</small></span>
      ${item.is_read ? '<span class="source-tag">Read</span>' : `<button type="button" data-read-notification="${escapeHtml(item.id)}">Mark read</button>`}</article>`).join("") : '<p class="muted">No notifications available on this device yet.</p>'}</div>
    <button id="refresh-notifications" class="secondary" type="button">Refresh notifications</button>
  </section>`;
}
function bindNotifications() {
  const list = document.querySelector("#notification-list");
  list?.querySelectorAll("[data-read-notification]").forEach(button => button.addEventListener("click", async () => {
    try {
      notificationItems = await markNotificationRead(currentSession, notificationItems, button.dataset.readNotification);
      renderWorkspace();
    } catch (error) { alert(error.message || "Could not update notification."); }
  }));
  document.querySelector("#refresh-notifications")?.addEventListener("click", async event => {
    const button = event.currentTarget; button.disabled = true;
    try {
      notificationItems = await loadNotifications(currentSession);
      if (navigator.onLine) await syncNotificationReads(currentSession);
      renderWorkspace();
    } catch (error) { alert(error.message || "Could not refresh notifications."); }
    finally { if (button.isConnected) button.disabled = false; }
  });
}
function roleTitle(role) { return ({admin:"Administrator",manager:"Manager",accountant:"Accountant",worker:"Cashier"})[role] || "Staff workspace"; }
function escapeHtml(value) { return String(value ?? "").replace(/[&<>"']/g, char => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[char])); }
function renderCashier(items) {
  const options = items.filter(x => x && x.active !== false && x.saleable !== false && x.internalUse !== true)
    .map(item => `<option value="${escapeHtml(item.id)}">${escapeHtml(item.name)} · ${Number(item.price || 0).toFixed(2)} · stock ${Number(item.stock || 0)}</option>`).join("");
  return `
    <section class="cashier-panel" id="cashier-panel">
      <div class="panel-title"><h3>Cashier · POS Catalogue</h3><span id="sync-state" class="source-tag">Ready</span></div>
      <div class="sale-entry"><label for="item-select">Catalogue item</label><select id="item-select"><option value="">Choose an item</option>${options}</select>
      <label for="item-qty">Quantity</label><input id="item-qty" type="number" min="0.01" step="0.01" value="1"><button id="add-item" type="button">Add to sale</button></div>
      <div id="cart-lines" class="cart-lines"><p class="muted">No items in this sale.</p></div>
      <div class="sale-fields">
        <label for="customer-name">Customer name (required for credit)</label><input id="customer-name" autocomplete="off">
        <label for="customer-phone">Customer phone</label><input id="customer-phone" autocomplete="off">
        <label for="sale-currency">Currency</label><select id="sale-currency"><option>USD</option><option>ZiG</option></select>
        <label for="payment-mode">Payment method 1</label><select id="payment-mode"><option>CASH</option><option>CREDIT</option><option>ECOCASH</option><option>BANK / SWIPE</option><option>DIRECT DEPOSIT</option></select>
        <label for="payment-amount">Payment amount 1</label><input id="payment-amount" type="number" min="0" step="0.01">
        <label for="payment-mode-2">Payment method 2 (optional)</label><select id="payment-mode-2"><option value="">No second payment</option><option>CASH</option><option>CREDIT</option><option>ECOCASH</option><option>BANK / SWIPE</option><option>DIRECT DEPOSIT</option></select>
        <label for="payment-amount-2">Payment amount 2</label><input id="payment-amount-2" type="number" min="0" step="0.01" value="0">
      </div>
      <p id="sale-total" class="sale-total">Total: 0.00</p><button id="complete-sale" type="button">Complete sale</button>
      <div id="receipt-actions" class="receipt-actions" hidden><button id="print-last-receipt" type="button">Print last receipt</button><span id="receipt-state" class="muted"></span></div>
      <div id="provisional-list" class="provisional-list"></div>
      <section id="receipt-preview" class="receipt-preview" hidden></section>
    </section>`;
}
function renderOfflineOperations(items = [], state = {}) {
  const requests = stockRequests.slice(0, 12).map(item => `<article class="cart-line"><span><strong>${escapeHtml(item.item_name)}</strong><br><small>${escapeHtml(item.quantity)} ${escapeHtml(item.unit)} · ${escapeHtml(item.status)}</small></span></article>`).join("") || '<p class="muted">No saved stock requests.</p>';
  const transfers = transferRecords.slice(0, 8).map(item => `<article class="cart-line"><span><strong>${escapeHtml(item.id)}</strong><br><small>${escapeHtml(item.from_branch)} → ${escapeHtml(item.to_branch)} · ${escapeHtml(item.status)}</small></span></article>`).join("") || '<p class="muted">No saved transfer history.</p>';
  const drafts = operationDrafts.map(item => { const uncertain=["SUBMISSION OUTCOME UNKNOWN","SUBMITTING — CHECK REQUIRED"].includes(item.status); const ready=["DRAFT — NEEDS ONLINE SUBMISSION","DRAFT — NOT A PAYMENT"].includes(item.status)||uncertain; const blocked=["SUBMISSION CONFLICT — REVIEW REQUIRED","SUBMISSION REJECTED — REVIEW REQUIRED"].includes(item.status); return `<article class="cart-line"><span><strong>${escapeHtml(item.kind)}</strong><br><small>${escapeHtml(item.status)} · ${escapeHtml(item.createdAt)}</small>${uncertain ? '<br><small class="muted">Safe retry reuses the original request key.</small>' : blocked ? '<br><small class="muted">Review the server response before editing or resubmitting.</small>' : ""}</span><button type="button" data-submit-draft="${escapeHtml(item.id)}" ${navigator.onLine && ready && !blocked ? "" : "disabled"}>${uncertain ? "Retry safely" : blocked ? "Review required" : "Submit online"}</button></article>`; }).join("") || '<p class="muted">No local operation drafts.</p>';
  return `<section class="status-panel"><h3>Stock request</h3><form id="stock-request-form">
    <label for="stock-item">Item or supply</label><input id="stock-item" required minlength="2" maxlength="120">
    <label for="stock-quantity">Quantity</label><input id="stock-quantity" type="number" min="0.01" step="0.01" required>
    <label for="stock-unit">Unit</label><input id="stock-unit" value="each" required maxlength="30">
    <label for="stock-priority">Priority</label><select id="stock-priority"><option>NORMAL</option><option>HIGH</option><option>URGENT</option></select>
    <label for="stock-reason">Reason</label><input id="stock-reason" maxlength="500">
    <button type="submit">Save stock request draft</button></form>
    <h4>Request history</h4><div>${requests}</div>
    <h3>Supplier payment request</h3><form id="supplier-payment-form">
    <label for="payment-payee">Supplier / payee</label><input id="payment-payee" required maxlength="160">
    <label for="payment-reference">Reference / PO number</label><input id="payment-reference" maxlength="100">
    <label for="payment-request-amount">Amount</label><input id="payment-request-amount" type="number" min="0.01" step="0.01" required>
    <label for="payment-request-currency">Currency</label><select id="payment-request-currency"><option>USD</option><option>ZWG</option></select>
    <label for="payment-request-mode">Payment method requested</label><select id="payment-request-mode"><option>CASH</option><option>BANK / SWIPE</option><option>ECOCASH</option></select>
    <label for="payment-request-note">Note</label><input id="payment-request-note" maxlength="500">
    <button type="submit">Save payment request draft</button></form>
    <h3>Branch transfer draft</h3><form id="branch-transfer-form">
    <label for="transfer-destination">Destination branch</label><select id="transfer-destination" required><option value="">Choose destination</option>${(state.branches || []).filter(branch => branch !== currentSession.user.branch).map(branch => `<option value="${escapeHtml(branch)}">${escapeHtml(branch)}</option>`).join("")}</select>
    <label for="transfer-item">Catalogue item</label><select id="transfer-item" required><option value="">Choose item</option>${items.filter(item => item && item.active !== false).map(item => `<option value="${escapeHtml(item.id)}">${escapeHtml(item.name)}</option>`).join("")}</select>
    <label for="transfer-quantity">Quantity</label><input id="transfer-quantity" type="number" min="0.01" step="0.01" required>
    <button type="submit">Save transfer draft</button></form>
    <h3>Branch transfer history</h3><div>${transfers}</div>
    <h3>Offline drafts</h3><div id="operation-drafts">${drafts}</div>
    <p class="muted">Drafts are not submitted or approved. Submit online explicitly.</p></section>`;
}
function bindOfflineOperations() {
  document.querySelector("#stock-request-form")?.addEventListener("submit", async event => {
    event.preventDefault();
    try {
      await createStockRequestDraft(currentSession, {
        itemName: document.querySelector("#stock-item").value,
        quantity: document.querySelector("#stock-quantity").value,
        unit: document.querySelector("#stock-unit").value,
        priority: document.querySelector("#stock-priority").value,
        reason: document.querySelector("#stock-reason").value
      });
      operationDrafts = await listOperationDrafts(currentSession);
      renderWorkspace();
      alert("Saved on this device. It has not been sent to management.");
    } catch (error) { alert(error.message || "Could not save draft."); }
  });
  document.querySelector("#branch-transfer-form")?.addEventListener("submit", async event => {
    event.preventDefault();
    try {
      await createTransferDraft(currentSession,{toBranch:document.querySelector("#transfer-destination").value,lines:[{itemId:document.querySelector("#transfer-item").value,quantity:document.querySelector("#transfer-quantity").value}]});
      operationDrafts=await listOperationDrafts(currentSession); renderWorkspace();
      alert("Transfer saved on this device as a draft. No stock has moved.");
    } catch(error) { alert(error.message || "Could not save transfer draft."); }
  });
  document.querySelector("#supplier-payment-form")?.addEventListener("submit", async event => {
    event.preventDefault();
    try {
      await createPaymentRequestDraft(currentSession,{payee:document.querySelector("#payment-payee").value,reference:document.querySelector("#payment-reference").value,amount:document.querySelector("#payment-request-amount").value,currency:document.querySelector("#payment-request-currency").value,mode:document.querySelector("#payment-request-mode").value,note:document.querySelector("#payment-request-note").value});
      operationDrafts=await listOperationDrafts(currentSession); renderWorkspace();
      alert("Saved locally. No money has been paid and management has not yet received this request.");
    } catch(error) { alert(error.message || "Could not save payment request draft."); }
  });
  document.querySelectorAll("[data-submit-draft]").forEach(button => button.addEventListener("click", async () => {
    button.disabled = true;
    try {
      const response = await submitOperationDraft(currentSession, button.dataset.submitDraft);
      operationDrafts = await listOperationDrafts(currentSession);
      stockRequests = (await loadStockRequests(currentSession)).items;
      transferRecords = (await loadBranchTransfers(currentSession)).items;
      renderWorkspace();
      alert(response.request ? "Stock request submitted: " + response.request.id : response.transfer ? "Branch transfer submitted: " + response.transfer.id : "Supplier payment request submitted for authorization: " + response.voucher.id);
    } catch (error) { alert(error.message || "Draft submission failed. Keep the draft and retry only after checking server status."); button.disabled = false; }
  }));
}
function receiptMarkup(sale, provisional) {
  const lines = (sale.lines || []).map(line => `<tr><td>${escapeHtml(line.name)}</td><td>${Number(line.qty || 0)}</td><td>${Number(line.unitPrice || 0).toFixed(2)}</td><td>${Number(line.total || 0).toFixed(2)}</td></tr>`).join("");
  const payments = (sale.payments || []).map(p => `<p>${escapeHtml(p.mode)}: ${Number(p.amount || 0).toFixed(2)} ${escapeHtml(sale.currency || "")}</p>`).join("");
  return `<div class="receipt-paper"><h2>Wimbrooke Investments</h2><p>Branch: ${escapeHtml(sale.branch || "")}</p><p>Receipt: ${escapeHtml(sale.id || "Pending")}</p><p>Date: ${escapeHtml(sale.date || "")}</p><p>Cashier: ${escapeHtml(sale.cashierName || "")}</p><p>Customer: ${escapeHtml(sale.customer || "Walk-in Customer")}</p>
  <table><thead><tr><th>Item</th><th>Qty</th><th>Price</th><th>Total</th></tr></thead><tbody>${lines}</tbody></table>
  <h3>Total: ${escapeHtml(sale.currency || "")} ${Number(sale.total || 0).toFixed(2)}</h3><h4>Payments</h4>${payments}
  ${provisional ? '<div class="receipt-warning">PROVISIONAL RECEIPT — NOT YET CONFIRMED BY SERVER</div>' : '<div class="receipt-confirmed">SERVER CONFIRMED</div>'}
  <p class="receipt-footer">Thank you for your business.</p></div>`;
}
function showReceipt(sale, provisional) {
  lastReceipt = { sale, provisional };
  const preview = document.querySelector("#receipt-preview");
  preview.innerHTML = receiptMarkup(sale, provisional);
  preview.hidden = false;
  document.querySelector("#receipt-actions").hidden = false;
  document.querySelector("#receipt-state").textContent = provisional ? "Provisional · pending sync" : "Confirmed by server";
}
function printLastReceipt() {
  if (!lastReceipt) return;
  const content = receiptMarkup(lastReceipt.sale, lastReceipt.provisional);
  const printWindow = window.open("", "_blank", "width=420,height=720");
  if (!printWindow) { alert("Allow pop-ups to print the receipt."); return; }
  // Register the load handler before writing/closing the popup document. Some mobile
  // browsers complete the document load immediately after close(), so assigning
  // onload afterwards can miss the event and leave the receipt unprinted.
  printWindow.onload = () => {
    printWindow.focus();
    printWindow.print();
  };
  printWindow.document.open();
  printWindow.document.write(`<!doctype html><html><head><title>Wimbrooke receipt</title><style>
    body{font:13px Arial,sans-serif;color:#111;margin:12px}.receipt-paper{max-width:360px;margin:auto}
    h2,h3,h4,p{text-align:center}table{width:100%;border-collapse:collapse;margin:14px 0}
    th,td{padding:6px 3px;border-bottom:1px solid #ddd;text-align:left;font-size:11px}
    .receipt-warning,.receipt-confirmed{font-weight:bold;text-align:center;border:1px solid #333;padding:9px;margin-top:16px}
    .receipt-footer{margin-top:20px}
    @page{margin:6mm}
  </style></head><body>${content}</body></html>`);
  printWindow.document.close();
}
function bindCashier() {
  const add = document.querySelector("#add-item");
  const currency = document.querySelector("#sale-currency");
  const paymentMode = document.querySelector("#payment-mode");
  const paymentAmount = document.querySelector("#payment-amount");
  const paymentMode2 = document.querySelector("#payment-mode-2");
  const paymentAmount2 = document.querySelector("#payment-amount-2");
  const itemSelect = document.querySelector("#item-select");
  const itemQty = document.querySelector("#item-qty");
  const totalEl = document.querySelector("#sale-total");
  const cartEl = document.querySelector("#cart-lines");
  const itemById = new Map((currentWorkspace.state.items || []).map(x => [String(x.id), x]));
  const format = value => Number(value || 0).toFixed(2);
  function total() {
    const rate = currency.value === "ZiG" ? Number(currentWorkspace.state.exchangeRateZiGPerUSD || currentWorkspace.state.currencySettings?.exchangeRateZiGPerUSD) : 1;
    return Math.round(cart.reduce((sum, line) => sum + Number(itemById.get(String(line.id))?.price || 0) * line.qty * rate, 0) * 100) / 100;
  }
  function drawCart() {
    cartEl.innerHTML = cart.length ? cart.map((line, index) => {
      const item = itemById.get(String(line.id));
      const rate = currency.value === "ZiG" ? Number(currentWorkspace.state.exchangeRateZiGPerUSD || currentWorkspace.state.currencySettings?.exchangeRateZiGPerUSD) : 1;
      return `<div class="cart-line"><span>${escapeHtml(item?.name)} × ${line.qty}</span><strong>${format(Number(item?.price || 0) * line.qty * rate)}</strong><button type="button" data-remove="${index}" class="remove-line">Remove</button></div>`;
    }).join("") : '<p class="muted">No items in this sale.</p>';
    totalEl.textContent = `Total: ${currency.value} ${format(total())}`;
    paymentAmount.value = paymentMode2.value ? format(Math.max(0, total() - Number(paymentAmount2.value || 0))) : format(total());
    cartEl.querySelectorAll("[data-remove]").forEach(button => button.addEventListener("click", () => { cart.splice(Number(button.dataset.remove), 1); drawCart(); }));
  }
  add.addEventListener("click", () => {
    const item = itemById.get(String(itemSelect.value)); const qty = Number(itemQty.value);
    if (!item || !Number.isFinite(qty) || qty <= 0) return;
    const current = cart.reduce((sum, line) => sum + (String(line.id) === String(item.id) ? line.qty : 0), 0);
    if (item.type === "STOCK" && current + qty > Number(item.stock || 0)) { alert("Quantity exceeds saved branch stock. Reconnect to refresh stock."); return; }
    cart.push({ id: item.id, qty }); drawCart();
  });
  currency.addEventListener("change", drawCart);
  paymentMode.addEventListener("change", () => { if (paymentMode.value === "CREDIT" && !document.querySelector("#customer-name").value.trim()) document.querySelector("#customer-name").focus(); });
  paymentMode2.addEventListener("change", () => {
    const enabled = Boolean(paymentMode2.value);
    paymentAmount2.disabled = !enabled;
    paymentAmount2.value = enabled ? format(total() / 2) : "0";
    paymentAmount.value = format(total() - Number(paymentAmount2.value || 0));
  });
  paymentAmount2.disabled = true;
  document.querySelector("#print-last-receipt").addEventListener("click", printLastReceipt);
  document.querySelector("#complete-sale").addEventListener("click", async () => {
    const button = document.querySelector("#complete-sale"); button.disabled = true;
    try {
      const draft = createSaleDraft({ workspace: currentWorkspace, lines: cart, payments: [
          { mode: paymentMode.value, amount: Number(paymentAmount.value) },
          ...(paymentMode2.value ? [{ mode: paymentMode2.value, amount: Number(paymentAmount2.value) }] : [])
        ],
        customerName: document.querySelector("#customer-name").value, customerPhone: document.querySelector("#customer-phone").value, currency: currency.value });
      await saveProvisionalSale({ workspace: currentWorkspace, session: currentSession, draft });
      cart = []; drawCart(); document.querySelector("#customer-name").value = ""; document.querySelector("#customer-phone").value = "";
      if (navigator.onLine) {
        const results = await syncCashierSales(currentWorkspace, currentSession.token);
        const confirmed = results.filter(x => x.status === "synced").map(x => x.sale);
        if (confirmed.length) { showReceipt(confirmed[confirmed.length - 1], false); document.querySelector("#sync-state").textContent = "Server confirmed"; }
        else { showReceipt(draft.sale, true); document.querySelector("#sync-state").textContent = "Awaiting sync"; }
      } else {
        showReceipt(draft.sale, true); document.querySelector("#sync-state").textContent = "Offline · queued";
      }
      await renderPending();
    } catch (error) { alert(error.message || "Could not save this sale."); }
    finally { button.disabled = false; }
  });
  drawCart(); renderPending();
}
async function renderPending() {
  const list = document.querySelector("#provisional-list"); if (!list) return;
  const pending = await listProvisionalSales(currentWorkspace);
  list.innerHTML = pending.length ? `<h4>Provisional receipts awaiting sync (${pending.length})</h4>` +
    pending.map(sale => `<div class="cart-line"><span>${escapeHtml(sale.id)} · ${escapeHtml(sale.status)}</span><strong>${escapeHtml(sale.currency)} ${Number(sale.total || 0).toFixed(2)}</strong><button type="button" data-print-pending="${escapeHtml(sale.clientRequestId)}">Print</button></div>`).join("") :
    '<p class="muted">No provisional receipts waiting to sync.</p>';
  list.querySelectorAll("[data-print-pending]").forEach(button => button.addEventListener("click", () => {
    const sale = pending.find(x => x.clientRequestId === button.dataset.printPending);
    if (sale) { showReceipt(sale, true); document.querySelector("#receipt-preview").scrollIntoView({behavior:"smooth",block:"start"}); }
  }));
}
async function syncOfflineOperations(session=currentSession) {
  if(!session||!navigator.onLine)return [];
  const operationResults=await syncOperationDrafts(session).catch(()=>[]);
  const paymentResults=await syncSupplierPaymentDrafts(session,currentWorkspace?.state?.activeBranch||session.user.branch||"").catch(()=>[]);
  const results=[...operationResults,...paymentResults];
  if(results.length) {
    operationDrafts=await listOperationDrafts(session).catch(()=>operationDrafts);
    await refreshOrdersPayments().catch(()=>{});
    if(results.some(item=>item.status==="synced")) {
      stockRequests=await loadStockRequests(session).then(x=>x.items).catch(()=>stockRequests);
      transferRecords=await loadBranchTransfers(session).then(x=>x.items).catch(()=>transferRecords);
      if(["admin","manager","accountant"].includes(session.user.role)) await refreshApprovals().catch(()=>{});
    }
    renderWorkspace();
  }
  return results;
}
async function enterWorkspace(session) {
  currentSession = session; currentWorkspace = await loadPosWorkspace(session);
  contactRecords = await cacheBusinessContacts(session,currentWorkspace);
  workspacePanel.hidden = false; form.hidden = true;
  notificationItems = await loadNotifications(session).catch(() => []);
  renderWorkspace();
  await refreshOrdersPayments();
  await refreshManagementPanels();
  if (["admin","manager","accountant"].includes(session.user.role)) await refreshApprovals().catch(error=>{approvalData.error=error.message||"Approval data unavailable.";renderWorkspace();});
  if (navigator.onLine) await syncNotificationReads(session).catch(() => {});
  if (navigator.onLine && session.user.role === "worker") {
    const results = await syncCashierSales(currentWorkspace, session.token);
    const confirmed = results.filter(x => x.status === "synced").map(x => x.sale);
    if (confirmed.length) { showReceipt(confirmed[confirmed.length - 1], false); await refreshContactRecords(); await renderPending(); }
  }
  await syncOfflineOperations(session);
}

setupForm?.addEventListener("submit", async event => {
  event.preventDefault();
  const button = document.querySelector("#setup-submit");
  button.disabled = true;
  setupMessage.textContent = "";
  try {
    const session = await createInitialAdmin({
      setupToken: document.querySelector("#setup-token").value,
      username: document.querySelector("#setup-username").value,
      email: document.querySelector("#setup-email").value,
      name: document.querySelector("#setup-name").value,
      password: document.querySelector("#setup-password").value
    });
    document.querySelector("#setup-token").value = "";
    document.querySelector("#setup-password").value = "";
    setupForm.hidden = true;
    await enterWorkspace(session);
  } catch (error) {
    setupMessage.textContent = error.message || "Administrator setup failed.";
  } finally {
    button.disabled = false;
  }
});

async function checkInitialSetup() {
  if (currentSession || !setupForm) return;
  try {
    const status = await apiRequest("/api/setup/status");
    if (status.setupRequired) {
      form.hidden = true;
      setupForm.hidden = false;
    }
  } catch {
    // Keep normal sign-in visible if the development API is temporarily unavailable.
  }
}

form.addEventListener("submit", async event => {
  event.preventDefault(); signInButton.disabled = true; signInButton.textContent = "Signing in…"; message.textContent = "";
  try { const session = await signIn(document.querySelector("#identifier").value, document.querySelector("#password").value); document.querySelector("#password").value = ""; await enterWorkspace(session); }
  catch (error) { message.textContent = error.message || "Sign-in failed."; }
  finally { signInButton.disabled = false; signInButton.textContent = "Sign in"; }
});
window.addEventListener("online", async () => {
  updateConnection();
  if (currentSession) {
    notificationItems = await loadNotifications(currentSession).catch(() => notificationItems);
    await syncNotificationReads(currentSession).catch(() => {});
    renderWorkspace();
    await refreshOrdersPayments();
    await refreshManagementPanels();
  }
  if (currentSession?.user.role === "worker" && currentWorkspace) {
    const results = await syncCashierSales(currentWorkspace, currentSession.token).catch(() => []);
    const confirmed = results.filter(x => x.status === "synced").map(x => x.sale);
    if (confirmed.length) { showReceipt(confirmed[confirmed.length - 1], false); document.querySelector("#sync-state")?.replaceChildren("Synced"); await refreshContactRecords(); await renderPending(); }
  }
  if (currentSession) await syncOfflineOperations(currentSession);
});
window.addEventListener("offline", updateConnection);
try { const session = await verifySavedSession(); if (session) await enterWorkspace(session); }
catch (error) { showLogin(`Saved session retained. Reconnect to verify it: ${error.message}`); }
// Never block the first paint on the setup-status network request.
// The explicit ?setup=1 link must show the one-time setup form immediately.
updateConnection();
if (new URLSearchParams(location.search).get("setup") === "1" && setupForm) {
  form.hidden = true;
  setupForm.hidden = false;
}
void checkInitialSetup();
