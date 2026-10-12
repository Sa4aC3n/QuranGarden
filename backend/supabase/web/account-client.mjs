const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const TOKEN = /^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/;
const MAX_RESPONSE_BYTES = 65536;

// Error codes are deliberately public and contain no backend response or credentials.
export class AccountPageError extends Error {
  constructor(code) {
    super(code);
    this.name = "AccountPageError";
    this.code = code;
  }
}

export function inspectPublicConfiguration(input) {
  if (input?.url === "" && input?.publishableKey === "") return Object.freeze({ status: "pending" });
  try {
    if (typeof input?.url !== "string" || typeof input?.publishableKey !== "string") throw 0;
    if (input.url !== input.url.trim() || input.publishableKey !== input.publishableKey.trim()) throw 0;
    const url = new URL(input.url);
    if (url.protocol !== "https:" || url.username || url.password || url.port ||
        !/^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.supabase\.co$/.test(url.hostname) ||
        url.pathname !== "/" || url.search || url.hash ||
        !/^sb_publishable_[A-Za-z0-9_-]{16,512}$/.test(input.publishableKey)) throw 0;
    return Object.freeze({ status: "ready", url: url.origin, publishableKey: input.publishableKey });
  } catch {
    return Object.freeze({ status: "invalid" });
  }
}

function canonicalFamily(value) {
  if (value === null) return null;
  if (!value || typeof value !== "object" || Array.isArray(value) ||
      typeof value.family_id !== "string" || !UUID.test(value.family_id)) {
    throw new AccountPageError("INVALID_RESPONSE");
  }
  return value.family_id.toLowerCase();
}

async function readBoundedJson(response) {
  const contentType = response.headers.get("content-type") || "";
  const contentLength = response.headers.get("content-length");
  if (!/^application\/json(?:\s*;|$)/i.test(contentType) ||
      (contentLength !== null && (!/^\d+$/.test(contentLength) || Number(contentLength) > MAX_RESPONSE_BYTES))) {
    await response.body?.cancel();
    throw new AccountPageError("INVALID_RESPONSE");
  }
  if (!response.body) throw new AccountPageError("INVALID_RESPONSE");
  const reader = response.body.getReader();
  const chunks = [];
  let length = 0;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      length += value.byteLength;
      if (length > MAX_RESPONSE_BYTES) {
        await reader.cancel();
        throw new AccountPageError("INVALID_RESPONSE");
      }
      chunks.push(value);
    }
    const bytes = new Uint8Array(length);
    let offset = 0;
    for (const chunk of chunks) {
      bytes.set(chunk, offset);
      offset += chunk.byteLength;
    }
    try {
      return JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(bytes));
    } catch {
      throw new AccountPageError("INVALID_RESPONSE");
    } finally {
      bytes.fill(0);
      for (const chunk of chunks) chunk.fill(0);
    }
  } finally {
    reader.releaseLock();
  }
}

// All session state stays in this closure. There is no refresh, persistence or signup.
export function createAccountClient(publicConfiguration, { fetcher = globalThis.fetch, now = Date.now } = {}) {
  const config = inspectPublicConfiguration(publicConfiguration);
  if (config.status !== "ready") {
    throw new AccountPageError(config.status === "pending" ? "SETUP_PENDING" : "INVALID_CONFIGURATION");
  }
  let generation = 0;
  let busy = false;
  let session = null;
  const controllers = new Set();

  function ensureGeneration(expected) {
    if (generation !== expected) throw new AccountPageError("SESSION_CLEARED");
  }

  async function request(path, body, token, expectedGeneration, { logout = false, keepalive = false } = {}) {
    const controller = new AbortController();
    controllers.add(controller);
    const timeout = setTimeout(() => controller.abort(), 20000);
    try {
      const headers = { apikey: config.publishableKey, "Content-Type": "application/json", Accept: "application/json" };
      if (token) headers.Authorization = `Bearer ${token}`;
      const response = await fetcher(`${config.url}${path}`, {
        method: "POST", headers, body: body === null ? undefined : JSON.stringify(body),
        credentials: "omit", cache: "no-store", redirect: "error", mode: "cors",
        referrerPolicy: "no-referrer", signal: controller.signal, keepalive,
      });
      if (expectedGeneration !== null) ensureGeneration(expectedGeneration);
      if (logout) {
        await response.body?.cancel();
        return response.status === 204;
      }
      if (!response.ok) {
        await response.body?.cancel();
        throw new AccountPageError("REQUEST_REJECTED");
      }
      const result = await readBoundedJson(response);
      if (expectedGeneration !== null) ensureGeneration(expectedGeneration);
      return result;
    } catch (error) {
      if (error instanceof AccountPageError) throw error;
      if (expectedGeneration !== null && generation !== expectedGeneration) throw new AccountPageError("SESSION_CLEARED");
      throw new AccountPageError("NETWORK_ERROR");
    } finally {
      clearTimeout(timeout);
      controllers.delete(controller);
    }
  }

  function clearState() {
    generation += 1;
    busy = false;
    const previousToken = session?.accessToken || "";
    session = null;
    for (const controller of controllers) controller.abort();
    controllers.clear();
    return previousToken;
  }

  async function revokeToken(token, keepalive = false) {
    if (!token) return false;
    try {
      return await request("/auth/v1/logout?scope=local", null, token, null, { logout: true, keepalive });
    } catch {
      return false;
    } finally {
      token = "";
    }
  }

  function clear({ revoke = true, keepalive = false } = {}) {
    let token = clearState();
    if (revoke && token) void revokeToken(token, keepalive);
    token = "";
  }

  function view() {
    if (!session) return null;
    if (now() >= session.expiresAt) {
      clear();
      return null;
    }
    return Object.freeze({ email: session.email, familyId: session.familyId, expiresAt: session.expiresAt });
  }

  async function signIn(email, password) {
    if (busy || session) throw new AccountPageError("OPERATION_BUSY");
    if (typeof email !== "string" || email.length > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) ||
        typeof password !== "string" || password.length < 1 || password.length > 1024) {
      throw new AccountPageError("INVALID_CREDENTIAL_INPUT");
    }
    busy = true;
    const operationGeneration = generation;
    let token = "";
    try {
      const auth = await request("/auth/v1/token?grant_type=password", { email, password }, null, operationGeneration);
      password = "";
      if (!auth || typeof auth.access_token !== "string" || auth.access_token.length > 16384 ||
          !TOKEN.test(auth.access_token)) throw new AccountPageError("INVALID_RESPONSE");
      token = auth.access_token;
      auth.access_token = "";
      auth.refresh_token = "";
      if (!auth.user || typeof auth.user.id !== "string" || !UUID.test(auth.user.id) ||
          auth.user.is_anonymous !== false || typeof auth.user.email !== "string" ||
          auth.user.email.toLowerCase() !== email.toLowerCase() ||
          !Number.isSafeInteger(auth.expires_in) || auth.expires_in < 1 || auth.expires_in > 86400) {
        throw new AccountPageError("INVALID_RESPONSE");
      }
      const expiresAt = now() + auth.expires_in * 1000;
      const familyId = canonicalFamily(await request("/rest/v1/rpc/qg_remote_family", {}, token, operationGeneration));
      ensureGeneration(operationGeneration);
      session = { accessToken: token, email: auth.user.email, familyId, expiresAt };
      token = "";
      return view();
    } catch (error) {
      password = "";
      if (generation === operationGeneration) clear();
      if (token) void revokeToken(token);
      if (error instanceof AccountPageError) throw error;
      throw new AccountPageError("INVALID_RESPONSE");
    } finally {
      token = "";
      password = "";
      if (generation === operationGeneration) busy = false;
    }
  }

  async function signOut() {
    let token = clearState();
    try {
      return Object.freeze({ serverRevoked: await revokeToken(token) });
    } finally {
      token = "";
    }
  }

  async function deleteAccount({ intent, familyId, acknowledged } = {}) {
    if (busy) throw new AccountPageError("OPERATION_BUSY");
    const current = view();
    if (!current) throw new AccountPageError("LOGIN_REQUIRED");
    if (acknowledged !== true || !["DELETE", "حذف"].includes(intent?.trim()) ||
        (current.familyId === null ? familyId !== null :
          typeof familyId !== "string" || familyId.trim().toLowerCase() !== current.familyId)) {
      throw new AccountPageError("CONFIRMATION_REQUIRED");
    }
    busy = true;
    const operationGeneration = generation;
    let deletionStarted = false;
    try {
      const ownedFamily = canonicalFamily(await request("/rest/v1/rpc/qg_remote_family", {}, session.accessToken, operationGeneration));
      if (ownedFamily !== current.familyId) throw new AccountPageError("FAMILY_CHANGED");
      ensureGeneration(operationGeneration);
      if (now() >= session.expiresAt) throw new AccountPageError("LOGIN_REQUIRED");
      deletionStarted = true;
      const result = await request("/rest/v1/rpc/qg_delete_parent_account", { p_family_id: current.familyId }, session.accessToken, operationGeneration);
      if (result?.deleted !== true) throw new AccountPageError("INVALID_RESPONSE");
      clear({ revoke: false });
      return Object.freeze({ deleted: true });
    } catch (error) {
      if (generation === operationGeneration) clear();
      if (deletionStarted) throw new AccountPageError("DELETE_OUTCOME_UNKNOWN");
      if (error instanceof AccountPageError) throw error;
      throw new AccountPageError("INVALID_RESPONSE");
    } finally {
      if (generation === operationGeneration) busy = false;
    }
  }

  return Object.freeze({ signIn, signOut, deleteAccount, view, clear });
}
