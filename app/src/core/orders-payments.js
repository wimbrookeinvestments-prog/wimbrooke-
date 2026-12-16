import { apiRequest } from "./api.js";
import { getRecord, putRecord } from "./local-db.js";

const uid=s=>String(s.user.id);
const branchOf=(s,selected)=>String(["worker","manager"].includes(s.user.role)?s.user.branch||"":selected||s.activeBranch||s.user.branch||"");
const key=(s,b)=>`orders-vouchers:${uid(s)}:${b}`;
const draftKey=(s,b)=>`order-payment-drafts:${uid(s)}:${b}`;\nconst paymentDraftLocks=new Set();

function safeRows(rows,kind) {
  return (Array.isArray(rows)?rows:[]).slice(0,500).map(x=>kind==="order"?{
    id:String(x.id||""),branch:String(x.branch||""),supplier:String(x.supplier||""),
    item:String(x.item||""),itemId:String(x.itemId||""),qty:Number(x.qty||0),
    receivedQty:Number(x.receivedQty||0),uom:String(x.uom||"each"),
    unitCost:Number(x.unitCost||0),total:Number(x.total||0),status:String(x.status||""),
    invoiceRef:String(x.invoiceRef||""),createdAt:String(x.created_at||x.createdAt||"")
  }:{
    id:String(x.id||""),branch:String(x.branch||""),poId:String(x.poId||""),
    payee:String(x.payee||""),amount:Number(x.amount||0),currency:String(x.currency||"USD"),
    mode:String(x.mode||""),status:String(x.status||""),reference:String(x.reference||x.invoiceRef||""),
    requestedAt:String(x.requested_at||x.created_at||""),requestedBy:String(x.requested_by||""),
    rejectionNote:String(x.rejection_note||"")
  });
}

export async function loadOrdersAndVouchers(session,selectedBranch) {
  const branch=branchOf(session,selectedBranch);
  if(!branch) throw new Error("Choose or confirm a branch first.");
  const cacheKey=key(session,branch);
  if(navigator.onLine) {
    try {
      const r=await apiRequest(`/api/pos/state?branch=${encodeURIComponent(branch)}`,{token:session.token});
      const state=r.state||{};
      const data={orders:safeRows(state.orders,"order"),vouchers:safeRows(state.vouchers,"voucher"),branch,savedAt:new Date().toISOString()};
      await putRecord("meta",{key:cacheKey,userId:uid(session),branch,...data});
      return {...data,source:"server"};
    } catch(e) { if(e.code!=="NETWORK_ERROR") throw e; }
  }
  const cached=await getRecord("meta",cacheKey);
  if(!cached||cached.userId!==uid(session)) throw new Error("No saved order and payment register for this branch. Load it online first.");
  return {...cached,orders:safeRows(cached.orders,"order"),vouchers:safeRows(cached.vouchers,"voucher"),source:"device"};
}

function cleanLine(x) {
  const item=String(x.item||"").trim(),qty=Number(x.qty),unitCost=Number(x.unitCost);
  if(!item||item.length>180||!Number.isFinite(qty)||qty<=0||qty>100000||!Number.isFinite(unitCost)||unitCost<0||unitCost>100000000) throw new Error("Check the order item, quantity and unit cost.");
  return {item,itemId:String(x.itemId||""),qty,uom:String(x.uom||"each").slice(0,30),unitCost,total:Math.round(qty*unitCost*100)/100};
}

export async function createPurchaseOrderDraft(session,input,selectedBranch) {
  if(!["admin","manager"].includes(session.user.role)) throw new Error("Only administrators and managers can prepare purchase orders.");
  const branch=branchOf(session,selectedBranch),supplier=String(input.supplier||"").trim();
  if(!branch||!supplier||supplier.length>160) throw new Error("Select a branch and enter a valid supplier.");
  const lines=(Array.isArray(input.lines)?input.lines:[]).map(cleanLine);
  if(!lines.length||lines.length>50) throw new Error("Add between 1 and 50 order lines.");
  const draft={id:`local-order-${crypto.randomUUID()}`,branch,supplier,lines,total:Math.round(lines.reduce((a,x)=>a+x.total,0)*100)/100,status:"LOCAL DRAFT",createdAt:new Date().toISOString(),warning:"Not submitted, approved or payable."};
  const k=draftKey(session,branch),saved=await getRecord("meta",k),drafts=Array.isArray(saved?.drafts)?saved.drafts:[];
  drafts.push(draft);await putRecord("meta",{key:k,userId:uid(session),branch,drafts});return draft;
}

export async function createSupplierPaymentDraft(session,input,selectedBranch) {
  if(!["worker","admin","manager"].includes(session.user.role)) throw new Error("This role cannot prepare supplier payment requests.");
  const branch=branchOf(session,selectedBranch),payee=String(input.payee||"").trim(),amount=Number(input.amount),currency=String(input.currency||"USD").toUpperCase(),mode=String(input.mode||"").toUpperCase();
  if(!branch||!payee||payee.length>160||!Number.isFinite(amount)||amount<=0||amount>100000000||!["USD","ZWG"].includes(currency)||!["CASH","BANK / SWIPE","ECOCASH"].includes(mode)) throw new Error("Enter a supplier, valid amount, currency and supported payment method.");
  const draft={id:`local-payment-${crypto.randomUUID()}`,idempotencyKey:crypto.randomUUID(),branch,payee,amount:Math.round(amount*100)/100,currency,mode,reference:String(input.reference||"").slice(0,100),note:String(input.note||"").slice(0,500),status:"LOCAL DRAFT",createdAt:new Date().toISOString(),warning:"A draft is not an authorised or paid voucher."};
  const k=draftKey(session,branch),saved=await getRecord("meta",k),drafts=Array.isArray(saved?.drafts)?saved.drafts:[];
  drafts.push(draft);await putRecord("meta",{key:k,userId:uid(session),branch,drafts});return draft;
}

export async function listOrderPaymentDrafts(session,selectedBranch) {
  const branch=branchOf(session,selectedBranch),saved=await getRecord("meta",draftKey(session,branch));
  return Array.isArray(saved?.drafts)?saved.drafts:[];
}

// Supplier payment requests use the Worker's durable Idempotency-Key contract.
export async function submitSupplierPaymentDraft(session,draftId,selectedBranch) {
  if(!navigator.onLine)throw new Error("Connect to the internet before submitting this request.");
  if(paymentDraftLocks.has(draftId))throw new Error("This payment request is already syncing.");
  paymentDraftLocks.add(draftId);
  try {
    const branch=branchOf(session,selectedBranch),k=draftKey(session,branch),saved=await getRecord("meta",k),drafts=Array.isArray(saved?.drafts)?saved.drafts:[],i=drafts.findIndex(x=>x.id===draftId);
    if(i<0)throw new Error("Payment draft not found.");
    const d=drafts[i],uncertain=["SUBMISSION OUTCOME UNKNOWN","SUBMITTING — CHECK REQUIRED"].includes(d.status);
    if(!["LOCAL DRAFT",...uncertain?[]:[]].includes(d.status)&&!uncertain)throw new Error("This payment draft is not ready to submit.");
    if(session.user.role!=="worker")throw new Error("Only an assigned cashier can submit this supplier-payment request.");
    const idempotencyKey=String(d.idempotencyKey||d.id||"");
    if(!idempotencyKey)throw new Error("This payment draft has no stable idempotency key and cannot be replayed safely.");
    const save=async updated=>{const current=await getRecord("meta",k),rows=Array.isArray(current?.drafts)?current.drafts:[];const pos=rows.findIndex(x=>x.id===draftId);if(pos>=0)rows[pos]=updated;await putRecord("meta",{key:k,userId:uid(session),branch,drafts:rows});};
    const submitting={...d,idempotencyKey,status:"SUBMITTING — CHECK REQUIRED",submissionStartedAt:new Date().toISOString()};
    await save(submitting);
    let r;
    try {
      r=await apiRequest("/api/worker/payment-requests",{method:"POST",token:session.token,headers:{"Idempotency-Key":idempotencyKey},body:{payee:d.payee,amount:d.amount,currency:d.currency,mode:d.mode,reference:d.reference,note:d.note}});
    } catch(e) {
      if(e?.code==="NETWORK_ERROR"||e?.status>=500||e?.code==="UNKNOWN") {
        await save({...submitting,status:"SUBMISSION OUTCOME UNKNOWN",lastError:"Response not confirmed; retry will reuse the same idempotency key."});
        const retryError=new Error("Payment request outcome is not confirmed. It will retry safely with the same key.");retryError.code="OUTCOME_UNKNOWN";retryError.status=e?.status||0;throw retryError;
      }
      if(e?.code==="UNAUTHENTICATED"){await save({...d,status:"LOCAL DRAFT",lastError:"Sign in again before syncing."});throw e;}
      await save({...submitting,status:e?.code==="CONFLICT"?"SUBMISSION CONFLICT — REVIEW REQUIRED":"SUBMISSION REJECTED — REVIEW REQUIRED",lastError:String(e.message||"Submission rejected.")});
      throw e;
    }
    const voucher=r.voucher;
    if(!voucher?.id||voucher.status!=="PENDING_AUTHORIZATION") {
      await save({...submitting,status:"SUBMISSION OUTCOME UNKNOWN",lastError:"Server response did not confirm the pending voucher."});
      const retryError=new Error("The server did not confirm the voucher. It will retry with the same key.");retryError.code="OUTCOME_UNKNOWN";throw retryError;
    }
    const current=await getRecord("meta",k),rows=Array.isArray(current?.drafts)?current.drafts:[];
    await putRecord("meta",{key:k,userId:uid(session),branch,drafts:rows.filter(x=>x.id!==draftId)});
    return voucher;
  } finally {paymentDraftLocks.delete(draftId);}
}

export async function syncSupplierPaymentDrafts(session,selectedBranch) {
  if(!session?.token||!navigator.onLine||session.user.role!=="worker")return [];
  const drafts=await listOrderPaymentDrafts(session,selectedBranch);
  const pending=drafts.filter(d=>["LOCAL DRAFT","SUBMISSION OUTCOME UNKNOWN","SUBMITTING — CHECK REQUIRED"].includes(d.status)&&String(d.idempotencyKey||d.id||"").length>=8).sort((a,b)=>String(a.createdAt||"").localeCompare(String(b.createdAt||"")));
  const results=[];
  for(const draft of pending) {
    if(!navigator.onLine)break;
    try {const voucher=await submitSupplierPaymentDraft(session,draft.id,selectedBranch);results.push({id:draft.id,status:"synced",voucher});}
    catch(error){results.push({id:draft.id,status:error?.code||"pending",message:error?.message||"Sync needs review."});if(["NETWORK_ERROR","UNAUTHENTICATED","OUTCOME_UNKNOWN"].includes(error?.code)||error?.status>=500)break;}
  }
  return results;
}
