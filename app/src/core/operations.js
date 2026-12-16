import { apiRequest } from "./api.js";
import { getRecord, putRecord } from "./local-db.js";

const draftKey = session => `operation-drafts:${session.user.id}:${session.user.branch || "all"}`;
const submittingDrafts = new Set();
export async function listOperationDrafts(session) {
  const record = await getRecord("meta", draftKey(session));
  return Array.isArray(record?.value) ? record.value : [];
}
async function saveDraft(session, draft) {
  const drafts = await listOperationDrafts(session);
  drafts.unshift(draft);
  await putRecord("meta", { key: draftKey(session), value: drafts, savedAt: new Date().toISOString() });
  return draft;
}
export async function createPaymentRequestDraft(session, input) {
  if (session.user.role !== "worker" || !session.user.branch) throw new Error("Only an assigned cashier can request a supplier payment.");
  const payee=String(input.payee||"").trim(), reference=String(input.reference||"").trim(), note=String(input.note||"").trim();
  const amount=Number(input.amount), currency=String(input.currency||"USD").toUpperCase(), mode=String(input.mode||"").toUpperCase();
  if (!payee || payee.length>160 || !Number.isFinite(amount) || amount<=0 || amount>100000000 || !["USD","ZWG"].includes(currency) || !["CASH","BANK / SWIPE","ECOCASH"].includes(mode)) throw new Error("Enter a supplier, valid amount, USD or ZWG, and Cash, Bank or EcoCash.");
  return saveDraft(session,{id:`local-payment-${crypto.randomUUID()}`,idempotencyKey:crypto.randomUUID(),kind:"supplier-payment-request",status:"DRAFT — NOT A PAYMENT",createdAt:new Date().toISOString(),payload:{payee,reference,note,amount:Math.round(amount*100)/100,currency,mode}});
}
export async function createStockRequestDraft(session, input) {
  if (session.user.role !== "worker" || !session.user.branch) throw new Error("Only a cashier assigned to a branch can request stock.");
  const itemName=String(input.itemName||"").trim(), quantity=Number(input.quantity), unit=String(input.unit||"each").trim(), priority=String(input.priority||"NORMAL").toUpperCase();
  if(itemName.length<2||!Number.isFinite(quantity)||quantity<=0||quantity>1000000||!unit||!["NORMAL","HIGH","URGENT"].includes(priority)) throw new Error("Enter a valid item, quantity, unit and priority.");
  return saveDraft(session,{id:`local-stock-${crypto.randomUUID()}`,idempotencyKey:crypto.randomUUID(),kind:"stock-request",status:"DRAFT — NEEDS ONLINE SUBMISSION",createdAt:new Date().toISOString(),payload:{itemName,quantity,unit,priority,reason:String(input.reason||"").trim().slice(0,500)}});
}
export async function createTransferDraft(session, input) {
  const fromBranch=String(input.fromBranch||session.user.branch||"").trim(),toBranch=String(input.toBranch||"").trim(),lines=Array.isArray(input.lines)?input.lines:[];
  if(!["admin","manager","worker"].includes(session.user.role)) throw new Error("Your role cannot create branch transfers.");
  if(!fromBranch||!toBranch||fromBranch===toBranch||!lines.length||lines.length>100) throw new Error("Choose different branches and add at least one item.");
  if(["manager","worker"].includes(session.user.role)&&fromBranch!==session.user.branch) throw new Error("You can only send stock from your assigned branch.");
  const normalized=lines.map(line=>({itemId:String(line.itemId||""),quantity:Number(line.quantity)}));
  if(normalized.some(line=>!line.itemId||!Number.isFinite(line.quantity)||line.quantity<=0)) throw new Error("Transfer items and quantities must be valid.");
  return saveDraft(session,{id:`local-transfer-${crypto.randomUUID()}`,idempotencyKey:crypto.randomUUID(),kind:"branch-transfer",status:"DRAFT — NEEDS ONLINE SUBMISSION",createdAt:new Date().toISOString(),payload:{fromBranch,toBranch,lines:normalized}});
}
export async function submitOperationDraft(session,draftId) {
  if(!navigator.onLine) throw new Error("Reconnect before submitting this draft. It has not been sent.");
  if(submittingDrafts.has(draftId)) throw new Error("This draft is already syncing.");
  submittingDrafts.add(draftId);
  try {
    const drafts=await listOperationDrafts(session),draft=drafts.find(item=>item.id===draftId);
    if(!draft) throw new Error("Draft not found on this account.");
    const uncertain=["SUBMISSION OUTCOME UNKNOWN","SUBMITTING — CHECK REQUIRED"].includes(draft.status);
    const ready=["DRAFT — NEEDS ONLINE SUBMISSION","DRAFT — NOT A PAYMENT"].includes(draft.status);
    if(!ready&&!uncertain) throw new Error("This draft is not ready for submission.");
    const idempotencyKey=String(draft.idempotencyKey||draft.id||"");
    if(!idempotencyKey) throw new Error("This draft has no stable idempotency key and cannot be replayed safely.");
    const endpoints={"stock-request":"/api/cashier/stock-requests","branch-transfer":"/api/branch-transfers","supplier-payment-request":"/api/worker/payment-requests"};
    const expected={"stock-request":"request","branch-transfer":"transfer","supplier-payment-request":"voucher"};
    const endpoint=endpoints[draft.kind];if(!endpoint)throw new Error("Unknown draft type.");
    const save=async updated=>putRecord("meta",{key:draftKey(session),value:(await listOperationDrafts(session)).map(item=>item.id===draftId?updated:item),savedAt:new Date().toISOString()});
    const submitting={...draft,status:"SUBMITTING — CHECK REQUIRED",idempotencyKey,submissionStartedAt:new Date().toISOString()};
    await save(submitting);
    let response;
    try {
      response=await apiRequest(endpoint,{method:"POST",token:session.token,headers:{"Idempotency-Key":idempotencyKey},body:draft.payload});
    } catch(error) {
      if(error?.code==="NETWORK_ERROR"||error?.status>=500||error?.code==="UNKNOWN") {
        await save({...submitting,status:"SUBMISSION OUTCOME UNKNOWN",submissionError:"The response was not confirmed. A retry will reuse the same idempotency key."});
        const retryError=new Error("The result is not confirmed yet. The draft is safely retained and will retry with the same key when online.");retryError.code="OUTCOME_UNKNOWN";retryError.status=error?.status||0;throw retryError;
      }
      if(error?.code==="UNAUTHENTICATED") {
        await save({...draft,status:"DRAFT — NEEDS ONLINE SUBMISSION",submissionError:"Sign in again before syncing."});
        throw error;
      }
      const blocked={...submitting,status:error?.code==="CONFLICT"?"SUBMISSION CONFLICT — REVIEW REQUIRED":"SUBMISSION REJECTED — REVIEW REQUIRED",submissionError:error?.message||"The server rejected this request."};
      await save(blocked);
      throw error;
    }
    const entity=response?.[expected[draft.kind]];
    if(!entity?.id) {
      await save({...submitting,status:"SUBMISSION OUTCOME UNKNOWN",submissionError:"Server response did not include a confirmed record ID."});
      throw new Error("The server response could not confirm the record. It will retry with the same key.");
    }
    await putRecord("meta",{key:draftKey(session),value:(await listOperationDrafts(session)).filter(item=>item.id!==draftId),savedAt:new Date().toISOString()});
    return response;
  } finally {
    submittingDrafts.delete(draftId);
  }
}

export async function syncOperationDrafts(session) {
  if(!session?.token||!navigator.onLine)return [];
  const drafts=await listOperationDrafts(session);
  const pending=drafts.filter(item=>
    ["DRAFT — NEEDS ONLINE SUBMISSION","DRAFT — NOT A PAYMENT","SUBMISSION OUTCOME UNKNOWN","SUBMITTING — CHECK REQUIRED"].includes(item.status)
    && String(item.idempotencyKey||item.id||"").length>=8
  ).sort((a,b)=>String(a.createdAt||"").localeCompare(String(b.createdAt||"")));
  const results=[];
  for(const draft of pending) {
    if(!navigator.onLine)break;
    try {
      const response=await submitOperationDraft(session,draft.id);
      results.push({id:draft.id,status:"synced",kind:draft.kind,response});
    } catch(error) {
      results.push({id:draft.id,status:error?.code||"pending",kind:draft.kind,message:error?.message||"Sync needs review."});
      if(error?.code==="NETWORK_ERROR"||error?.status>=500||error?.code==="UNAUTHENTICATED"||error?.code==="OUTCOME_UNKNOWN")break;
    }
  }
  return results;
}
