const API_BASE = document.querySelector('meta[name="api-base"]')?.content || "";

export class ApiError extends Error {
  constructor(message, { status = 0, code = "UNKNOWN", details = null } = {}) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

export async function apiRequest(path, { method = "GET", body, token, headers = {}, signal } = {}) {
  let response;
  try {
    response = await fetch(new URL(path, API_BASE || location.origin), {
      method,
      cache: "no-store",
      signal,
      headers: {
        Accept: "application/json",
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...headers
      },
      ...(body === undefined ? {} : { body: JSON.stringify(body) })
    });
  } catch (error) {
    throw new ApiError("The server could not be reached. Check your connection.", {
      code: "NETWORK_ERROR",
      details: error
    });
  }

  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    const code = response.status === 401 ? "UNAUTHENTICATED"
      : response.status === 403 ? "FORBIDDEN"
      : response.status === 409 ? "CONFLICT" : "HTTP_ERROR";
    throw new ApiError(data.error || data.message || `Request failed (${response.status}).`, {
      status: response.status, code, details: data
    });
  }
  return data;
}
