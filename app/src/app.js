import { signIn, verifySavedSession, signOut } from "./core/session.js";

const status = document.querySelector("#connection-status");
const form = document.querySelector("#login-form");
const message = document.querySelector("#login-message");
const signInButton = document.querySelector("#sign-in");
const workspace = document.querySelector("#workspace");
const signedInAs = document.querySelector("#signed-in-as");
const roleSummary = document.querySelector("#role-summary");

function updateConnection() {
  const online = navigator.onLine;
  status.textContent = online ? "Online · development" : "Offline · development";
  status.dataset.online = String(online);
}
function showWorkspace(session) {
  form.hidden = true;
  workspace.hidden = false;
  signedInAs.textContent = session.user.fullName || session.user.full_name || session.user.username || "Signed in";
  const role = session.user.role || "staff";
  const branch = session.user.branch ? ` · Assigned branch: ${session.user.branch}` : "";
  roleSummary.textContent = `Role: ${role}${branch}`;
}
function showLogin(text = "") {
  workspace.hidden = true;
  form.hidden = false;
  message.textContent = text;
}
form.addEventListener("submit", async event => {
  event.preventDefault();
  signInButton.disabled = true;
  signInButton.textContent = "Signing in…";
  message.textContent = "";
  try {
    const session = await signIn(
      document.querySelector("#identifier").value,
      document.querySelector("#password").value
    );
    document.querySelector("#password").value = "";
    showWorkspace(session);
  } catch (error) {
    message.textContent = error.message || "Sign-in failed.";
  } finally {
    signInButton.disabled = false;
    signInButton.textContent = "Sign in";
  }
});
document.querySelector("#sign-out").addEventListener("click", async () => {
  await signOut();
  showLogin("You have signed out.");
});

window.addEventListener("online", updateConnection);
window.addEventListener("offline", updateConnection);
updateConnection();

try {
  const session = await verifySavedSession();
  if (session) showWorkspace(session);
} catch (error) {
  // Keep the saved token when the server is unreachable; only 401/403 clears it.
  showLogin(`Saved session retained. Reconnect to verify it: ${error.message}`);
}
