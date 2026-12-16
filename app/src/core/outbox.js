import { putRecord, listRecords, deleteRecord } from "./local-db.js";

export async function enqueueCommand({ type, scope, actor, role, branch, payload, idempotencyKey = crypto.randomUUID() }) {
  if (!type || !scope || !actor || !role || !branch) {
    throw new Error("An offline command must include its type, account, role and assigned branch.");
  }
  const command = {
    id: idempotencyKey,
    idempotencyKey,
    type,
    scope,
    actor,
    role,
    branch,
    createdAt: new Date().toISOString(),
    schemaVersion: 1,
    payload,
    status: "pending",
    attempts: 0
  };
  await putRecord("outbox", command);
  return command;
}

export const listPendingCommands = scope => listRecords("outbox", "scope", scope);
export const acknowledgeCommand = id => deleteRecord("outbox", id);

export async function markCommandAttempt(command, error) {
  await putRecord("outbox", {
    ...command,
    attempts: (command.attempts || 0) + 1,
    lastAttemptAt: new Date().toISOString(),
    lastError: String(error?.message || error || "Sync failed"),
    status: error?.code === "CONFLICT" ? "conflict" : "pending"
  });
}
