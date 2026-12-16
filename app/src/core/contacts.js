import { getRecord, putRecord } from "./local-db.js";

const keyFor = session => `contacts:${session.user.id}:${session.user.branch || "all"}`;

function cleanRows(rows) {
  return (Array.isArray(rows) ? rows : []).filter(row => row && typeof row === "object")
    .slice(0,5000).map(row => ({...row}));
}

export async function cacheBusinessContacts(session, workspace) {
  const customers = cleanRows(workspace.state?.customers);
  const suppliers = cleanRows(workspace.state?.suppliers);
  const snapshot = {
    key: keyFor(session), userId: String(session.user.id),
    branch: String(session.user.branch || workspace.state?.activeBranch || ""),
    customers, suppliers, savedAt: new Date().toISOString(),
    source: workspace.source || "server"
  };
  await putRecord("meta", snapshot);
  return snapshot;
}

export async function loadCachedBusinessContacts(session) {
  const saved = await getRecord("meta", keyFor(session));
  if (!saved || saved.userId !== String(session.user.id)) return {customers:[],suppliers:[],savedAt:null,source:"empty"};
  return {...saved,customers:cleanRows(saved.customers),suppliers:cleanRows(saved.suppliers),source:"device"};
}

export function findCustomers(records, query = "") {
  const q=String(query||"").trim().toLowerCase();
  return (records||[]).filter(row => !q || [row.name,row.phone,row.email,row.id].some(value=>String(value||"").toLowerCase().includes(q)))
    .slice(0,50);
}
