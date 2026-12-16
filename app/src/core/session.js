import { apiRequest, ApiError } from "./api.js";

const TOKEN_KEY = "wimbrooke_next_session_token_v1";
const USER_KEY = "wimbrooke_next_session_user_v1";

export function readSession() {
  try {
    const token = localStorage.getItem(TOKEN_KEY);
    const user = JSON.parse(localStorage.getItem(USER_KEY) || "null");
    return token && user ? { token, user } : null;
  } catch {
    return null;
  }
}

function saveSession({ token, user }) {
  if (!token || !user) throw new Error("The sign-in response did not include a session token and user.");
  localStorage.setItem(TOKEN_KEY, token);
  localStorage.setItem(USER_KEY, JSON.stringify(user));
  return { token, user };
}

export async function createInitialAdmin({ setupToken, username, email, name, password }) {
  const data = await apiRequest("/api/setup/admin", {
    method: "POST",
    headers: { "X-Setup-Token": setupToken },
    body: { username, email, name, password }
  });
  return saveSession(data);
}

export async function signIn(identifier, password) {
  const data = await apiRequest("/api/auth/login", {
    method: "POST",
    body: { identifier: identifier.trim(), password }
  });
  return saveSession(data);
}

export async function verifySavedSession() {
  const session = readSession();
  if (!session) return null;
  try {
    const data = await apiRequest("/api/auth/me", { token: session.token });
    if (!data.user) throw new ApiError("The server did not return a verified user.", { code: "INVALID_SESSION_RESPONSE" });
    localStorage.setItem(USER_KEY, JSON.stringify(data.user));
    return { token: session.token, user: data.user };
  } catch (error) {
    if (error.code === "UNAUTHENTICATED" || error.code === "FORBIDDEN") {
      clearSession();
      return null;
    }
    // A network failure is not proof that a saved session is invalid.
    throw error;
  }
}

export function clearSession() {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(USER_KEY);
}

export async function signOut() {
  const session = readSession();
  clearSession();
  if (session?.token) {
    try { await apiRequest("/api/auth/logout", { method: "POST", token: session.token }); }
    catch { /* Local sign-out remains effective when the network is unavailable. */ }
  }
}

export function getOfflineBridge() {
  const bridge = window.WimbrookeOffline;
  return bridge && typeof bridge.verifyOfflineCredential === "function" &&
    typeof bridge.readSession === "function" ? bridge : null;
}
