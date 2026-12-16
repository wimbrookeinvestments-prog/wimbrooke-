import { apiRequest } from "./api.js";
import { getRecord, putRecord } from "./local-db.js";

const userId=session=>String(session.user.id);
const branchFor=(session,selectedBranch)=>String(session.user.role==="worker"||session.user.role==="manager"?session.user.branch||"":selectedBranch||session.activeBranch||session.user.branch||"");
const docsKey=session=>`documents:${userId(session)}:${branchFor(session)}`;
const draftsKey=session=>`document-drafts:${userId(session)}:${branchFor(session)}`;

function cleanDocument(row) {
  const p=row?.payload||{};
  return {
    id:String(row.id||p.id||""),docType:String(row.doc_type||p.type||""),
    docNumber:String(row.doc_number||p.number||""),branch:String(row.branch||p.branch||""),
    status:String(row.status||p.status||""),createdAt:String(row.created_at||""),
    payload:{
      id:String(p.id||""),type:String(p.type||""),number:String(p.number||""),
      branch:String(p.branch||""),issueDate:String(p.issueDate||""),dueDate:String(p.dueDate||""),
      currency:p.currency==="ZiG"?"ZiG":"USD",customer:String(p.customer||""),
      customerPhone:String(p.customerPhone||""),customerEmail:String(p.customerEmail||""),
      lines:(Array.isArray(p.lines)?p.lines:[]).slice(0,100).map(x=>({
        name:String(x.name||""),description:String(x.description||""),
        qty:Number(x.qty||0),unit:String(x.unit||"each"),unitPrice:Number(x.unitPrice||0),total:Number(x.total||0)
      })),
      subtotal:Number(p.subtotal||0),discount:Number(p.discount||0),total:Number(p.total||0),
      balanceDue:Number(p.balanceDue||0),convertedTo:String(p.convertedTo||"")
    }
  };
}

function validateDraft(input) {
  if(!["QUOTE","INVOICE"].includes(input.type)) throw new Error("Choose a quotation or invoice.");
  const customer=String(input.customer||"").trim();
  if(!customer||customer.length>160) throw new Error("Enter a customer name (maximum 160 characters).");
  for(const field of ["issueDate","dueDate"]) if(!/^\d{4}-\d{2}-\d{2}$/.test(String(input[field]||""))) throw new Error("Enter valid issue and due dates.");
  if(!Array.isArray(input.lines)||!input.lines.length||input.lines.length>100) throw new Error("Add between 1 and 100 document lines.");
  const lines=input.lines.map(x=>{
    const name=String(x.name||"").trim(),qty=Number(x.qty),unitPrice=Number(x.unitPrice);
    if(!name||name.length>180||!Number.isFinite(qty)||qty<=0||qty>100000000||!Number.isFinite(unitPrice)||unitPrice<0||unitPrice>1000000000) throw new Error("Check each line description, quantity and unit price.");
    return {name,description:String(x.description||"").slice(0,400),qty,unit:String(x.unit||"each").slice(0,30),unitPrice,total:Math.round(qty*unitPrice*100)/100};
  });
  const subtotal=Math.round(lines.reduce((sum,x)=>sum+x.total,0)*100)/100,discount=Number(input.discount||0);
  if(!Number.isFinite(discount)||discount<0) throw new Error("Enter a valid discount.");
  const appliedDiscount=Math.min(subtotal,discount);
  return {
    type:input.type,customer,customerPhone:String(input.customerPhone||"").slice(0,80),
    customerEmail:String(input.customerEmail||"").slice(0,160),
    issueDate:input.issueDate,dueDate:input.dueDate,currency:input.currency==="ZiG"?"ZiG":"USD",
    lines,subtotal,discount:appliedDiscount,total:Math.round((subtotal-appliedDiscount)*100)/100
  };
}

export async function loadBusinessDocuments(session,selectedBranch) {
  const branch=branchFor(session,selectedBranch),key=`documents:${userId(session)}:${branch}`;
  if(!branch) throw new Error("Select or confirm the assigned branch before opening documents.");
  if(navigator.onLine) {
    try {
      const response=await apiRequest(`/api/documents?branch=${encodeURIComponent(branch)}`,{token:session.token});
      const documents=(Array.isArray(response.documents)?response.documents:[]).map(cleanDocument);
      await putRecord("meta",{key,userId:userId(session),branch,documents,savedAt:new Date().toISOString()});
      return {documents,source:"server",savedAt:new Date().toISOString()};
    } catch(error) { if(error.code!=="NETWORK_ERROR") throw error; }
  }
  const saved=await getRecord("meta",key);
  if(!saved||saved.userId!==userId(session)) throw new Error("No saved document register for this branch. Load it while online first.");
  return {documents:(saved.documents||[]).map(cleanDocument),source:"device",savedAt:saved.savedAt};
}

export async function saveDocumentDraft(session,input,selectedBranch) {
  const branch=branchFor(session,selectedBranch);
  if(!branch) throw new Error("A valid branch is required.");
  const payload=validateDraft(input),key=`document-drafts:${userId(session)}:${branch}`,saved=await getRecord("meta",key);
  const drafts=Array.isArray(saved?.drafts)?saved.drafts:[];
  const draft={id:`local-document-${crypto.randomUUID()}`,branch,payload,status:"LOCAL DRAFT",createdAt:new Date().toISOString()};
  drafts.push(draft);
  await putRecord("meta",{key,userId:userId(session),branch,drafts});
  return draft;
}

export async function listDocumentDrafts(session,selectedBranch) {
  const branch=branchFor(session,selectedBranch),saved=await getRecord("meta",`document-drafts:${userId(session)}:${branch}`);
  return Array.isArray(saved?.drafts)?saved.drafts:[];
}

export async function submitDocumentDraft(session,draftId,selectedBranch) {
  if(!navigator.onLine) throw new Error("Connect to the internet before submitting this document.");
  const key=`document-drafts:${userId(session)}:${branchFor(session,selectedBranch)}`,saved=await getRecord("meta",key),drafts=Array.isArray(saved?.drafts)?saved.drafts:[],index=drafts.findIndex(x=>x.id===draftId);
  if(index<0) throw new Error("Document draft not found.");
  const draft=drafts[index];
  if(draft.status!=="LOCAL DRAFT") throw new Error("This document has an uncertain or completed submission. Check the register before trying again.");
  drafts[index]={...draft,status:"SUBMITTING — CHECK REQUIRED"};
  await putRecord("meta",{key,userId:userId(session),branch:branchFor(session,selectedBranch),drafts});
  try {
    const response=await apiRequest(`/api/documents?branch=${encodeURIComponent(draft.branch)}`,{method:"POST",token:session.token,body:draft.payload});
    const doc=response.document||response;
    if(!doc.id||!doc.number) throw new Error("The server did not confirm the document ID and number.");
    await putRecord("meta",{key,userId:userId(session),branch:branchFor(session),drafts:drafts.filter(x=>x.id!==draftId)});
    return doc;
  } catch(error) {
    const current=await getRecord("meta",key),rows=Array.isArray(current?.drafts)?current.drafts:[];
    const pos=rows.findIndex(x=>x.id===draftId);
    if(pos>=0) {
      const uncertain=error.code==="NETWORK_ERROR"||!error.status||error.status>=500||error.status===409;
      rows[pos]={...rows[pos],status:uncertain?"SUBMISSION OUTCOME UNKNOWN":"SUBMISSION REJECTED — REVIEW REQUIRED",lastError:String(error.message||"Submission failed")};
      await putRecord("meta",{key,userId:userId(session),branch:branchFor(session),drafts:rows});
    }
    throw error;
  }
}
