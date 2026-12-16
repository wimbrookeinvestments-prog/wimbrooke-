const status = document.querySelector("#connection-status");
function updateConnection() {
  status.textContent = navigator.onLine ? "Online · development shell" : "Offline · development shell";
  status.dataset.online = String(navigator.onLine);
}
window.addEventListener("online", updateConnection);
window.addEventListener("offline", updateConnection);
updateConnection();
