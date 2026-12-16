import { apiRequest } from "./api.js";
import { getRecord, putRecord } from "./local-db.js";

const cacheKey = session => `notifications:${session.user.id}`;
const queueKey = session => `notification-reads:${session.user.id}`;

async function readQueue(session) {
  return (await getRecord("meta", queueKey(session)))?.value || { ids: [], all: false };
}
async function saveQueue(session, queue) {
  await putRecord("meta", { key: queueKey(session), value: queue });
}
function applyReadQueue(items, queue) {
  if (queue.all) return items.map(item => ({ ...item, is_read: true }));
  const ids = new Set(queue.ids.map(String));
  return items.map(item => ids.has(String(item.id)) ? { ...item, is_read: true } : item);
}

export async function loadNotifications(session) {
  const cached = (await getRecord("meta", cacheKey(session)))?.value || [];
  if (!navigator.onLine) return applyReadQueue(cached, await readQueue(session));
  try {
    const response = await apiRequest("/api/notifications", { token: session.token });
    const items = Array.isArray(response.notifications) ? response.notifications : [];
    await putRecord("meta", { key: cacheKey(session), value: items, savedAt: new Date().toISOString() });
    return applyReadQueue(items, await readQueue(session));
  } catch (error) {
    if (error.code !== "NETWORK_ERROR") throw error;
    return applyReadQueue(cached, await readQueue(session));
  }
}

export async function markNotificationRead(session, currentItems, id) {
  if (!id) return currentItems;
  const queue = await readQueue(session);
  const key = String(id);
  if (!queue.ids.includes(key)) queue.ids.push(key);
  await saveQueue(session, queue);
  const updated = currentItems.map(item => String(item.id) === key ? { ...item, is_read: true } : item);
  await putRecord("meta", { key: cacheKey(session), value: updated, savedAt: new Date().toISOString() });
  if (navigator.onLine) {
    try { await syncNotificationReads(session); }
    catch (error) { if (error.code !== "NETWORK_ERROR") throw error; }
  }
  return updated;
}

export async function syncNotificationReads(session) {
  if (!navigator.onLine) return [];
  const queue = await readQueue(session);
  if (!queue.all && !queue.ids.length) return [];
  if (queue.all) {
    await apiRequest("/api/notifications/read", { method: "POST", token: session.token, body: { all: true } });
    queue.all = false;
    await saveQueue(session, queue);
  }
  const remaining = [...queue.ids];
  while (remaining.length) {
    const id = remaining[0];
    await apiRequest("/api/notifications/read", { method: "POST", token: session.token, body: { id } });
    remaining.shift();
    await saveQueue(session, { ids: remaining, all: false });
  }
  return queue.ids;
}
