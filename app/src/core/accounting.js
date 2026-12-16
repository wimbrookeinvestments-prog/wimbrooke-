import { apiRequest } from "./api.js";
import { getRecord, putRecord } from "./local-db.js";

const identity = session => String(session.user.id);
const scopeKey = (session, branch) => `accounting:${identity(session)}:${branch || "ALL"}`;
const draftKey = session => `accounting-journal-drafts:${identity(session)}`;

function requireAdmin(session) {
  if (session?.user?.role !== "admin") throw new Error("Administrator access is required for accounting records.");
}

function safeSnapshot(value) {
  if (!value || typeof value !== "object") throw new Error("Accounting snapshot is invalid.");
  return {
    accounts: (Array.isArray(value.accounts) ? value.accounts : []).map(x => ({
      id:String(x.id),code:String(x.code||""),name:String(x.name||""),
      account_type:String(x.account_type||""),normal_balance:String(x.normal_balance||""),
      is_active:Number(x.is_active)===1?1:0,system_account:Number(x.system_account)===1?1:0
    })),
    journals: (Array.isArray(value.journals) ? value.journals : []).map(x => ({
      id:String(x.id),entry_no:String(x.entry_no||""),entry_date:String(x.entry_date||""),
      description:String(x.description||""),branch:String(x.branch||""),currency:String(x.currency||""),
      status:String(x.status||""),total_debit:Number(x.total_debit||0),total_credit:Number(x.total_credit||0)
    })),
    branches:(Array.isArray(value.branches)?value.branches:[]).map(String),
    trialBalance:(Array.isArray(value.trialBalance)?value.trialBalance:[]).map(x=>({
      id:String(x.id||""),code:String(x.code||""),name:String(x.name||""),
      account_type:String(x.account_type||""),currency:String(x.currency||""),
      debit:Number(x.debit||0),credit:Number(x.credit||0)
    })),
    summary:value.summary&&typeof value.summary==="object"?{
      accountCount:Number(value.summary.accountCount||0),
      postedCount:Number(value.summary.postedCount||0),
      draftCount:Number(value.summary.draftCount||0)
    }:{}
  };
}

export async function loadAccountingSnapshot(session, branch="ALL") {
  requireAdmin(session);
  const key=scopeKey(session,branch);
  if(navigator.onLine) {
    try {
      const snapshot=await apiRequest(`/api/admin/accounting/bootstrap?branch=${encodeURIComponent(branch)}`,{token:session.token});
      const safe=safeSnapshot(snapshot);
      await putRecord("meta",{key,userId:identity(session),branch,snapshot:safe,savedAt:new Date().toISOString()});
      return {...safe,source:"server"};
    } catch(error) {
      if(error.code!=="NETWORK_ERROR") throw error;
    }
  }
  const saved=await getRecord("meta",key);
  if(!saved||saved.userId!==identity(session)) throw new Error("No saved accounting snapshot for this administrator and branch. Connect once while online.");
  return {...safeSnapshot(saved.snapshot),source:"device",savedAt:saved.savedAt};
}

export async function loadAccountingReport(session,{branch="ALL",from,to}={}) {
  requireAdmin(session);
  if(!/^\d{4}-\d{2}-\d{2}$/.test(String(from||""))||!/^\d{4}-\d{2}-\d{2}$/.test(String(to||""))||from>to) throw new Error("Choose a valid reporting date range.");
  const key=`${scopeKey(session,branch)}:report:${from}:${to}`;
  if(navigator.onLine) {
    try {
      const report=await apiRequest(`/api/admin/accounting/reports?branch=${encodeURIComponent(branch)}&from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`,{token:session.token});
      await putRecord("meta",{key,userId:identity(session),branch,from,to,report,savedAt:new Date().toISOString()});
      return {...report,source:"server"};
    } catch(error) { if(error.code!=="NETWORK_ERROR") throw error; }
  }
  const saved=await getRecord("meta",key);
  if(!saved||saved.userId!==identity(session)) throw new Error("No saved report exists for this branch and date range. Load it while online first.");
  return {...saved.report,source:"device",savedAt:saved.savedAt};
}

export async function createJournalDraft(session,{snapshot,entryDate,description,branch,currency="USD",exchangeRate=1,sourceType="MANUAL",lines=[]}) {
  requireAdmin(session);
  if(!snapshot||!snapshot.branches?.includes(branch)) throw new Error("Choose a branch from the saved accounting snapshot.");
  if(!/^\d{4}-\d{2}-\d{2}$/.test(String(entryDate||""))) throw new Error("Enter a valid journal date.");
  if(String(description||"").trim().length<3||String(description).length>300) throw new Error("Enter a journal description.");
  if(!["USD","ZiG"].includes(currency)||!Number.isFinite(Number(exchangeRate))||Number(exchangeRate)<=0) throw new Error("Currency or exchange rate is invalid.");
  if(!["MANUAL","OPENING_BALANCE"].includes(sourceType)||!Array.isArray(lines)||lines.length<2||lines.length>50) throw new Error("A journal needs between 2 and 50 lines.");
  const accounts=new Map(snapshot.accounts.filter(a=>a.is_active===1).map(a=>[String(a.id),a]));
  let debit=0,credit=0;
  const clean=lines.map((line,index)=>{
    const accountId=String(line.accountId||""),dr=Number(line.debit||0),cr=Number(line.credit||0),memo=String(line.memo||"").trim();
    const account=accounts.get(accountId);
    if(!account||!Number.isFinite(dr)||!Number.isFinite(cr)||dr<0||cr<0||((dr>0)===(cr>0))||memo.length>200) throw new Error("Each line needs an active account and exactly one positive debit or credit.");
    if(sourceType==="OPENING_BALANCE"&&!["ASSET","LIABILITY","EQUITY"].includes(account.account_type)) throw new Error("Opening balances can use asset, liability and equity accounts only.");
    debit+=dr;credit+=cr;
    return {accountId,debit:dr,credit:cr,memo,lineNo:index+1};
  });
  if(debit<=0||Math.abs(debit-credit)>0.005) throw new Error("Debits and credits must balance.");
  const key=draftKey(session),saved=await getRecord("meta",key),drafts=Array.isArray(saved?.drafts)?saved.drafts:[];
  const draft={id:`local-journal-${crypto.randomUUID()}`,status:"LOCAL DRAFT",entryDate,description:String(description).trim(),branch,currency,exchangeRate:Number(exchangeRate),sourceType,lines:clean,debit,credit,createdAt:new Date().toISOString()};
  drafts.push(draft);
  await putRecord("meta",{key,userId:identity(session),drafts});
  return draft;
}

export async function listJournalDrafts(session) {
  requireAdmin(session);
  const saved=await getRecord("meta",draftKey(session));
  return Array.isArray(saved?.drafts)?saved.drafts:[];
}

export async function submitJournalDraft(session,draftId) {
  requireAdmin(session);
  if(!navigator.onLine) throw new Error("Connect to the internet before submitting a journal.");
  const key=draftKey(session),saved=await getRecord("meta",key),drafts=Array.isArray(saved?.drafts)?saved.drafts:[],index=drafts.findIndex(x=>x.id===draftId);
  if(index<0) throw new Error("Journal draft not found.");
  const draft=drafts[index];
  if(draft.status!=="LOCAL DRAFT") throw new Error("This journal has an uncertain or completed submission. Do not retry it until management verifies the server record.");
  drafts[index]={...draft,status:"SUBMITTING — CHECK REQUIRED"};
  await putRecord("meta",{key,userId:identity(session),drafts});
  try {
    const response=await apiRequest("/api/admin/accounting/journals",{method:"POST",token:session.token,body:{
      entryDate:draft.entryDate,description:draft.description,branch:draft.branch,currency:draft.currency,
      exchangeRate:draft.exchangeRate,sourceType:draft.sourceType,lines:draft.lines
    }});
    if(!response.id||!response.entryNo) throw new Error("The server did not confirm the journal ID.");
    const remaining=drafts.filter(x=>x.id!==draftId);
    await putRecord("meta",{key,userId:identity(session),drafts:remaining});
    return response;
  } catch(error) {
    const current=await getRecord("meta",key);
    const rows=Array.isArray(current?.drafts)?current.drafts:[];
    const pos=rows.findIndex(x=>x.id===draftId);
    if(pos>=0) {
      const uncertain=error.code==="NETWORK_ERROR"||!error.status||error.status>=500||error.status===409;
      rows[pos]={...rows[pos],status:uncertain?"SUBMISSION OUTCOME UNKNOWN":"SUBMISSION REJECTED — REVIEW REQUIRED",lastError:String(error.message||"Submission failed")};
      await putRecord("meta",{key,userId:identity(session),drafts:rows});
    }
    throw error;
  }
}
