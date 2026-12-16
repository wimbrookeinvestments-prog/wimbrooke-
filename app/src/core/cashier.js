import { apiRequest } from "./api.js";
import { getRecord, putRecord } from "./local-db.js";
import { enqueueCommand, listPendingCommands, markCommandAttempt, acknowledgeCommand } from "./outbox.js";

const snapshotKey = user => `pos:${user.id}:${user.branch || "admin"}`;
const scopeFor = user => `user:${user.id}:branch:${user.branch || "admin"}`;

export async function loadPosWorkspace(session, selectedBranch = "") {
  const { user, token } = session;
  const branch = user.role === "worker" ? user.branch : (user.role === "admin" ? String(selectedBranch || "") : user.branch);
  const url = branch ? `/api/pos/state?branch=${encodeURIComponent(branch)}` : "/api/pos/state";
  try {
    const response = await apiRequest(url, { token });
    if (!response.state || !response.user) throw new Error("The POS workspace response was incomplete.");
    const actualBranch = branch || response.user.branch || response.state.activeBranch;
    const scopedUser = { ...user, branch: actualBranch };
    const snapshot = {
      key: snapshotKey(scopedUser),
      scope: scopeFor(scopedUser),
      savedAt: new Date().toISOString(),
      updatedAt: response.updatedAt,
      user: response.user,
      state: response.state
    };
    await putRecord("snapshots", snapshot);
    return { ...snapshot, source: "server" };
  } catch (error) {
    if (error.code !== "NETWORK_ERROR") throw error;
    const cacheUser = user.role === "admin" && selectedBranch ? { ...user, branch: selectedBranch } : user;
    const cached = await getRecord("snapshots", snapshotKey(cacheUser));
    if (!cached) throw new Error("No saved branch workspace is available offline on this device yet.");
    return { ...cached, source: "device" };
  }
}

export function createSaleDraft({ workspace, lines, payments, customerName = "", customerPhone = "", currency = "USD" }) {
  const state = workspace.state;
  const catalogue = new Map((state.items || []).map(item => [String(item.id), item]));
  if (!Array.isArray(lines) || !lines.length) throw new Error("Add at least one item.");
  if (!Array.isArray(payments) || !payments.length || payments.length > 2) throw new Error("Enter one or two payment methods.");
  if (!["USD", "ZiG"].includes(currency)) throw new Error("Choose USD or ZiG.");
  const factor = currency === "ZiG" ? Number(state.exchangeRateZiGPerUSD || state.currencySettings?.exchangeRateZiGPerUSD) : 1;
  if (!Number.isFinite(factor) || factor <= 0) throw new Error("The saved exchange rate is unavailable.");
  const quantities = new Map();
  for (const line of lines) {
    const id = String(line.id || "");
    const qty = Number(line.qty);
    if (!id || !Number.isFinite(qty) || qty <= 0) throw new Error("Sale quantities must be greater than zero.");
    quantities.set(id, (quantities.get(id) || 0) + qty);
  }
  const receiptLines = [];
  let subtotal = 0;
  for (const [id, qty] of quantities) {
    const item = catalogue.get(id);
    if (!item || item.active === false || item.saleable === false || item.internalUse === true) throw new Error("An item is unavailable in the saved catalogue.");
    if (item.type === "STOCK" && Number(item.stock || 0) < qty) throw new Error(`Insufficient saved stock for ${item.name}.`);
    const base = Number(item.price);
    if (!Number.isFinite(base) || base < 0) throw new Error(`The saved price for ${item.name} is invalid.`);
    const baseTotal = Math.round(base * qty * 100) / 100;
    const total = Math.round(baseTotal * factor * 100) / 100;
    subtotal = Math.round((subtotal + total) * 100) / 100;
    receiptLines.push({ id: item.id, name: String(item.name || "Item"), type: item.type, uom: String(item.uom || "each"), qty, unitPrice: Math.round(base * factor * 100) / 100, total, baseUsdUnitPrice: base, baseUsdTotal: baseTotal });
  }
  const accepted = new Set(["CASH", "CREDIT", "ECOCASH", "BANK / SWIPE", "DIRECT DEPOSIT"]);
  let paid = 0;
  const normalizedPayments = payments.map(payment => {
    const mode = String(payment.mode || "").trim().toUpperCase();
    const amount = Number(payment.amount);
    if (!accepted.has(mode) || !Number.isFinite(amount) || amount <= 0) throw new Error("A payment method or amount is invalid.");
    paid = Math.round((paid + amount) * 100) / 100;
    return { mode, amount: Math.round(amount * 100) / 100 };
  });
  if (Math.abs(paid - subtotal) > 0.009) throw new Error("Payment amounts must equal the sale total.");
  if (normalizedPayments.some(x => x.mode === "CREDIT") && !customerName.trim()) throw new Error("A customer name is required for a credit sale.");
  const electronicPending = normalizedPayments.some(x => !["CASH", "CREDIT"].includes(x.mode));
  const createdOffline = navigator.onLine === false;
  const clientRequestId = `cashier-${crypto.randomUUID()}`;
  const createdAt = new Date().toISOString();
  const sale = {
    id: `PENDING-${clientRequestId.slice(-12)}`, clientRequestId, date: createdAt,
    branch: workspace.user.branch || state.activeBranch,
    cashierName: workspace.user.fullName || workspace.user.username,
    customer: customerName.trim() || "Walk-in Customer", customerPhone: customerPhone.trim(),
    currency, exchangeRate: factor, lines: receiptLines, subtotal, total: subtotal,
    payments: normalizedPayments,
    status: createdOffline && electronicPending ? "PENDING PAYMENT VERIFICATION" : "PENDING SYNC",
    paymentVerificationPending: createdOffline && electronicPending,
    offline: createdOffline, provisional: true
  };
  const payload = {
    clientRequestId,
    lines: receiptLines.map(line => ({ id: line.id, qty: line.qty })),
    payments: normalizedPayments,
    customerName: customerName.trim(),
    customerPhone: customerPhone.trim(),
    currency,
    docType: "CASH RECEIPT",
    ...(createdOffline && electronicPending ? { offlinePendingVerification: true } : {})
  };
  return { sale, payload, createdAt };
}

export async function saveProvisionalSale({ workspace, session, draft }) {
  if (session.user.role !== "worker" || !session.user.branch) throw new Error("Only a cashier with an assigned branch can save a sale.");
  return enqueueCommand({
    type: "cashier-sale",
    scope: workspace.scope,
    actor: session.user.id,
    role: session.user.role,
    branch: session.user.branch,
    idempotencyKey: draft.sale.clientRequestId,
    payload: { ...draft.payload, receiptSnapshot: draft.sale, createdAt: draft.createdAt }
  });
}

export async function listProvisionalSales(workspace) {
  const commands = await listPendingCommands(workspace.scope);
  return commands.filter(x => x.type === "cashier-sale").map(x => ({
    ...x.payload.receiptSnapshot,
    status: x.payload.receiptSnapshot?.status || "PENDING SYNC",
    offline: x.payload.receiptSnapshot?.offline === true,
    provisional: true
  }));
}

export async function syncCashierSales(workspace, token) {
  if (!navigator.onLine) return [];
  const commands = (await listPendingCommands(workspace.scope)).filter(x => x.type === "cashier-sale").sort((a, b) => a.createdAt.localeCompare(b.createdAt));
  const results = [];
  for (const command of commands) {
    try {
      const payload = { ...command.payload };
      delete payload.receiptSnapshot;
      delete payload.createdAt;
      const response = await apiRequest("/api/cashier/sales", {
        method: "POST", token,
        headers: { "Idempotency-Key": command.idempotencyKey },
        body: payload
      });
      if (!response.sale || response.sale.id === command.payload.receiptSnapshot?.id) throw new Error("The server did not return a confirmed receipt.");
      await acknowledgeCommand(command.id);
      results.push({ id: command.id, status: "synced", sale: response.sale });
    } catch (error) {
      await markCommandAttempt(command, error);
      results.push({ id: command.id, status: error.code || "failed", message: error.message });
      if (error.code === "UNAUTHENTICATED" || error.code === "FORBIDDEN") break;
    }
  }
  return results;
}
