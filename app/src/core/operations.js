import { apiRequest } from "./api.js";
import { getRecord, putRecord } from "./local-db.js";

const key = (kind, session) => `module:${kind}:${session.user.id}:${session.user.branch || "all"}`;
const draftKey = session => `operation-drafts:${session.user.id}:${session.user.branch || "all"}`;

async function loadList(kind, path, session, field) {
  const cacheKey = key(kind, session);
  try {
    if (!navigator.onLine) throw Object.assign(new Error("Offline"), { code: "NETWORK_ERROR" });
    const response = await apiRequest(path, { token: session.token });
    const items = Array.isArray(response[field]) ? response[field] : [];
    await putRecord("meta", { key: cacheKey, value: items, savedAt: new Date().toISOString() });
    return { items, source: "server", savedAt: new Date().toISOString() };
  } catch (error) {
    if (error.code !== "NETWORK_ERROR") throw error;
    const cached = await getRecord("meta", cacheKey);
    if (!cached) throw new Error("No saved history is available offline. Open this section online once to cache it.");
    return { items: Array.isArray(cached.value) ? cached.value : [], source: "device", savedAt: cached.savedAt };
  }
}

export const loadStockRequests = session =>
  loadList("stock-requests", "/api/cashier/stock-requests", session, "requests");

export const loadBranchTransfers = session =>
  loadList("branch-transfers", "/api/branch-transfers", session, "transfers");

export async function listOperationDrafts(session) {
  const record = await getRecord("meta", draftKey(session));
  return Array.isArray(record?.value) ? record.value : [];
}

async function saveDraft(session, draft) {
  const drafts = await listOperationDrafts(session);
  drafts.unshift(draft);
  await putRecord("meta", { key: draftKey(session), value: drafts, savedAt: new Date().toISOString() });
  return drafts;
}

export async function createStockRequestDraft(session, input) {
  if (session.user.role !== "worker" || !session.user.branch) throw new Error("Only a cashier assigned to a branch can request stock.");
  const itemName = String(input.itemName || "").trim();
  const quantity = Number(input.quantity);
  const unit = String(input.unit || "each").trim();
  const priority = String(input.priority || "NORMAL").toUpperCase();
  if (itemName.length < 2 || !Number.isFinite(quantity) || quantity <= 0 || quantity > 1000000 || !unit || !["NORMAL","HIGH","URGENT"].includes(priority)) {
    throw new Error("Enter a valid item, quantity, unit and priority.");
  }
  const draft = { id: `local-stock-${crypto.randomUUID()}`, kind: "stock-request", status: "DRAFT — NEEDS ONLINE SUBMISSION", createdAt: new Date().toISOString(), payload: { itemName, quantity, unit, priority, reason: String(input.reason || "").trim().slice(0,500) } };
  await saveDraft(session, draft);
  return draft;
}

export async function createTransferDraft(session, input) {
  const fromBranch = String(input.fromBranch || session.user.branch || "").trim();
  const toBranch = String(input.toBranch || "").trim();
  const lines = Array.isArray(input.lines) ? input.lines : [];
  if (!["admin","manager","worker"].includes(session.user.role)) throw new Error("Your role cannot create branch transfers.");
  if (!fromBranch || !toBranch || fromBranch === toBranch || !lines.length || lines.length > 100) throw new Error("Choose different branches and add at least one item.");
  if (["manager","worker"].includes(session.user.role) && fromBranch !== session.user.branch) throw new Error("You can only send stock from your assigned branch.");
  const normalized = lines.map(line => ({ itemId: String(line.itemId || ""), quantity: Number(line.quantity) }));
  if (normalized.some(line => !line.itemId || !Number.isFinite(line.quantity) || line.quantity <= 0)) throw new Error("Transfer items and quantities must be valid.");
  const draft = { id: `local-transfer-${crypto.randomUUID()}`, kind: "branch-transfer", status: "DRAFT — NEEDS ONLINE SUBMISSION", createdAt: new Date().toISOString(), payload: { fromBranch, toBranch, lines: normalized } };
  await saveDraft(session, draft);
  return draft;
}

// These mutations are intentionally online-only until the server supports durable idempotency.
export async function submitOperationDraft(session, draftId) {
  if (!navigator.onLine) throw new Error("Reconnect before submitting this draft. It has not been sent.");
  const drafts = await listOperationDrafts(session);
  const draft = drafts.find(item => item.id === draftId);
  if (!draft) throw new Error("Draft not found on this account.");
  let response;
  if (draft.kind === "stock-request") {
    response = await apiRequest("/api/cashier/stock-requests", { method: "POST", token: session.token, body: draft.payload });
    if (!response.request?.id) throw new Error("The server did not return a confirmed stock request.");
  } else if (draft.kind === "branch-transfer") {
    response = await apiRequest("/api/branch-transfers", { method: "POST", token: session.token, body: draft.payload });
    if (!response.transfer?.id) throw new Error("The server did not return a confirmed branch transfer.");
  } else throw new Error("Unknown draft type.");
  const remaining = drafts.filter(item => item.id !== draftId);
  await putRecord("meta", { key: draftKey(session), value: remaining, savedAt: new Date().toISOString() });
  return response;
}
