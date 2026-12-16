import { apiRequest } from "./api.js";
import { listPendingCommands, acknowledgeCommand, markCommandAttempt } from "./outbox.js";

// Route adapters are deliberately explicit. Unknown command types stay queued.
const adapters = new Map();

export function registerSyncAdapter(type, adapter) {
  if (!type || typeof adapter !== "function") throw new TypeError("A sync type and adapter are required.");
  adapters.set(type, adapter);
}

export async function syncScope({ scope, token }) {
  const commands = await listPendingCommands(scope);
  const results = [];
  for (const command of commands.sort((a, b) => a.createdAt.localeCompare(b.createdAt))) {
    const adapter = adapters.get(command.type);
    if (!adapter) {
      results.push({ id: command.id, status: "waiting-for-adapter" });
      continue;
    }
    try {
      const result = await adapter(command, token, apiRequest);
      if (!result || result.confirmed !== true) throw new Error("The server did not confirm this command.");
      await acknowledgeCommand(command.id);
      results.push({ id: command.id, status: "synced" });
    } catch (error) {
      await markCommandAttempt(command, error);
      results.push({ id: command.id, status: error.code || "failed", message: error.message });
      if (error.code === "UNAUTHENTICATED" || error.code === "FORBIDDEN") break;
    }
  }
  return results;
}
