import { apiRequest } from "./api.js";
import { getRecord, putRecord } from "./local-db.js";

const draftKey = session => `operation-drafts:${session.user.id}:${session.user.branch || "all"}`;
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
  const drafts=await listOperationDrafts(session),draft=drafts.find(item=>item.id===draftId);
  if(!draft) throw new Error("Draft not found on this account.");
  if(draft.status==="SUBMISSION OUTCOME UNKNOWN"||draft.status==="SUBMITTING — CHECK REQUIRED") throw new Error("This submission may already have reached the server. Do not retry it until management checks whether it was received.");
  if(draft.status!=="DRAFT — NEEDS ONLINE SUBMISSION" && draft.status!=="DRAFT — NOT A PAYMENT") throw new Error("This draft is not ready for submission.");
  const endpoints={"stock-request":"/api/cashier/stock-requests","branch-transfer":"/api/branch-transfers","supplier-payment-request":"/api/worker/payment-requests"};
  const expected={"stock-request":"request","branch-transfer":"transfer","supplier-payment-request":"voucher"};
  const endpoint=endpoints[draft.kind]; if(!endpoint) throw new Error("Unknown draft type.");
  const save=async updated=>putRecord("meta",{key:draftKey(session),value:drafts.map(item=>item.id===draftId?updated:item),savedAt:new Date().toISOString()});
  const submitting={...draft,status:"SUBMITTING — CHECK REQUIRED",submissionStartedAt:new Date().toISOString()};
  await save(submitting);
  let response;
  try {
    response=await apiRequest(endpoint,{method:"POST",token:session.token,headers:{"Idempotency-Key":draft.idempotencyKey||draft.id},body:draft.payload});
  } catch(error) {
    if(error?.code==="NETWORK_ERROR") {
      await save({...submitting,status:"SUBMISSION OUTCOME UNKNOWN",submissionError:"Connection lost before the server response was received."});
      throw new Error("Connection lost. The server may have received this request. It is locked to prevent a duplicate. Ask management to check before any retry.");
    }
    await save({...draft,status:draft.status,submissionError:error?.message||"Server rejected the request."});
    throw error;
  }
  const entity=response?.[expected[draft.kind]];
  if(!entity?.id) {
    await save({...submitting,status:"SUBMISSION OUTCOME UNKNOWN",submissionError:"Server response did not include a confirmed record ID."});
    throw new Error("The server response could not confirm the record. Draft locked to prevent a duplicate; ask management to check.");
  }
  await putRecord("meta",{key:draftKey(session),value:drafts.filter(item=>item.id!==draftId),savedAt:new Date().toISOString()});
  return response;
}
