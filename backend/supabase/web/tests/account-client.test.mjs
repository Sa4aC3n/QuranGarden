import assert from "node:assert/strict";
import fs from "node:fs/promises";
import test from "node:test";
import { AccountPageError, createAccountClient, inspectPublicConfiguration } from "../account-client.mjs";

const CONFIG = { url: "https://testproject.supabase.co", publishableKey: "sb_publishable_test_public_only_1234567890" };
const FAMILY = "e21c5b23-17bb-4ecb-a5cc-6176b98f0c61";
const OTHER_FAMILY = "94c1c833-e815-4700-9b26-88c49b902b6f";
const TOKEN = "test.access.signature";
const EMAIL = "parent@example.invalid";
const PASSWORD = "synthetic-test-only-password";

function json(value, status = 200) {
  return new Response(JSON.stringify(value), { status, headers: { "content-type": "application/json" } });
}
function auth(overrides = {}) {
  return json({ access_token: TOKEN, refresh_token: "discarded-refresh-token", expires_in: 3600,
    user: { id: "af96cfef-fae0-4189-8cc7-9b55b167a455", email: EMAIL, is_anonymous: false }, ...overrides });
}
function fixture(responses, options = {}) {
  const calls = [];
  const fetcher = async (url, init) => {
    calls.push({ url, ...init });
    if (responses.length === 0) return new Response(null, { status: 204 });
    const next = responses.shift();
    if (typeof next === "function") return next(url, init);
    if (next instanceof Error) throw next;
    return next;
  };
  return { client: createAccountClient(CONFIG, { fetcher, ...options }), calls };
}
const confirmation = (familyId = FAMILY) => ({ intent: "DELETE", familyId, acknowledged: true });
async function signIn(client) { return client.signIn(EMAIL, PASSWORD); }

test("missing public configuration stays pending and rejects client activation", () => {
  assert.deepEqual(inspectPublicConfiguration({ url: "", publishableKey: "" }), { status: "pending" });
  assert.throws(() => createAccountClient({ url: "", publishableKey: "" }), { code: "SETUP_PENDING" });
});

test("configuration refuses secret/legacy keys and non-project destinations", () => {
  for (const url of ["http://testproject.supabase.co", "https://testproject.supabase.co.evil.invalid", "https://supabase.co", "https://user@testproject.supabase.co", "https://testproject.supabase.co/path", "https://testproject.supabase.co?token=test", "https://testproject.supabase.co#test", "https://testproject.supabase.co:444", "https://sub.testproject.supabase.co", " https://testproject.supabase.co"]) {
    assert.equal(inspectPublicConfiguration({ ...CONFIG, url }).status, "invalid", url);
  }
  for (const publishableKey of ["sb_secret_never_allowed_1234567890", "eyJ.legacy.anon", "service_role", "sb_publishable_short", `${CONFIG.publishableKey}\n`]) {
    assert.equal(inspectPublicConfiguration({ ...CONFIG, publishableKey }).status, "invalid");
  }
  assert.equal(inspectPublicConfiguration({ ...CONFIG, url: `${CONFIG.url}/` }).status, "ready");
});

test("password auth uses public apikey, RPC uses user bearer, and session view exposes no tokens", async () => {
  const { client, calls } = fixture([auth(), json({ family_id: FAMILY })]);
  const view = await signIn(client);
  assert.deepEqual(Object.keys(view).sort(), ["email", "expiresAt", "familyId"]);
  assert.ok(Object.isFrozen(view));
  assert.equal(view.familyId, FAMILY);
  assert.equal(calls[0].url, `${CONFIG.url}/auth/v1/token?grant_type=password`);
  assert.deepEqual(JSON.parse(calls[0].body), { email: EMAIL, password: PASSWORD });
  assert.equal(calls[0].headers.Authorization, undefined);
  assert.equal(calls[1].headers.Authorization, `Bearer ${TOKEN}`);
  for (const call of calls) {
    assert.equal(call.headers.apikey, CONFIG.publishableKey);
    assert.equal(call.credentials, "omit");
    assert.equal(call.cache, "no-store");
    assert.equal(call.redirect, "error");
    assert.equal(call.referrerPolicy, "no-referrer");
  }
  client.clear({ revoke: false });
});

test("permanent parent account and matching Auth email are required; issued session is revoked on failure", async () => {
  for (const user of [
    { id: "af96cfef-fae0-4189-8cc7-9b55b167a455", email: EMAIL, is_anonymous: true },
    { id: "af96cfef-fae0-4189-8cc7-9b55b167a455", email: "other@example.invalid", is_anonymous: false },
    { id: null, email: EMAIL, is_anonymous: false },
  ]) {
    const { client, calls } = fixture([auth({ user })]);
    await assert.rejects(signIn(client), { code: "INVALID_RESPONSE" });
    assert.equal(client.view(), null);
    assert.equal(calls.length, 2);
    assert.equal(calls[1].url, `${CONFIG.url}/auth/v1/logout?scope=local`);
    assert.equal(calls[1].headers.Authorization, `Bearer ${TOKEN}`);
  }
});

test("parent's exact immutable family is reread and sent after both explicit confirmations", async () => {
  const { client, calls } = fixture([auth(), json({ family_id: FAMILY }), json({ family_id: FAMILY }), json({ deleted: true })]);
  await signIn(client);
  assert.deepEqual(await client.deleteAccount(confirmation()), { deleted: true });
  assert.equal(calls[2].url, `${CONFIG.url}/rest/v1/rpc/qg_remote_family`);
  assert.equal(calls[3].url, `${CONFIG.url}/rest/v1/rpc/qg_delete_parent_account`);
  assert.deepEqual(JSON.parse(calls[3].body), { p_family_id: FAMILY });
  assert.equal(client.view(), null);
});

test("parents with no uploaded family can delete only after a second null-family check", async () => {
  const { client, calls } = fixture([auth(), json(null), json(null), json({ deleted: true })]);
  assert.equal((await signIn(client)).familyId, null);
  assert.deepEqual(await client.deleteAccount({ intent: "حذف", familyId: null, acknowledged: true }), { deleted: true });
  assert.deepEqual(JSON.parse(calls[3].body), { p_family_id: null });
});

test("incomplete or mismatched confirmation never sends even a metadata or delete request", async () => {
  const { client, calls } = fixture([auth(), json({ family_id: FAMILY })]);
  await signIn(client);
  for (const input of [undefined, { ...confirmation(), acknowledged: false }, { ...confirmation(), intent: "delete" }, { ...confirmation(), familyId: OTHER_FAMILY }, { ...confirmation(), familyId: null }]) {
    await assert.rejects(client.deleteAccount(input), { code: "CONFIRMATION_REQUIRED" });
  }
  assert.equal(calls.length, 2);
  client.clear({ revoke: false });
});

test("changed owned-family state clears credentials and prevents the destructive RPC", async () => {
  for (const [original, changed, expected] of [[FAMILY, OTHER_FAMILY, FAMILY], [null, FAMILY, null], [FAMILY, null, FAMILY]]) {
    const { client, calls } = fixture([auth(), json(original === null ? null : { family_id: original }), json(changed === null ? null : { family_id: changed })]);
    await signIn(client);
    await assert.rejects(client.deleteAccount(confirmation(expected)), { code: "FAMILY_CHANGED" });
    assert.equal(client.view(), null);
    assert.ok(calls.every((call) => !call.url.endsWith("qg_delete_parent_account")));
  }
});

test("destructive success requires deleted:true; uncertain responses are never retried", async () => {
  for (const response of [json({ deleted: false }), json({ deleted: "true" }), json({ message: "deleted" }), json({ secret: "private server detail" }, 500), new Error("token and private network details")]) {
    const { client, calls } = fixture([auth(), json({ family_id: FAMILY }), json({ family_id: FAMILY }), response]);
    await signIn(client);
    await assert.rejects(client.deleteAccount(confirmation()), (error) => {
      assert.equal(error.code, "DELETE_OUTCOME_UNKNOWN");
      assert.equal(error.cause, undefined);
      assert.equal(error.message, "DELETE_OUTCOME_UNKNOWN");
      return true;
    });
    assert.equal(client.view(), null);
    assert.equal(calls.filter((call) => call.url.endsWith("qg_delete_parent_account")).length, 1);
  }
});

test("sign-out clears local state before network acknowledgment and reports revocation honestly", async () => {
  for (const response of [new Response(null, { status: 204 }), new Response(null, { status: 401 }), new Error("offline")]) {
    const { client, calls } = fixture([auth(), json({ family_id: FAMILY }), response]);
    await signIn(client);
    const promise = client.signOut();
    assert.equal(client.view(), null);
    assert.equal((await promise).serverRevoked, response instanceof Response && response.status === 204);
    assert.equal(calls.at(-1).url, `${CONFIG.url}/auth/v1/logout?scope=local`);
    assert.equal(calls.at(-1).body, undefined);
  }
});

test("expiry requires a new login rather than refreshing or continuing deletion", async () => {
  let time = 1000000;
  const { client, calls } = fixture([auth({ expires_in: 1 }), json({ family_id: FAMILY })], { now: () => time });
  await signIn(client);
  time += 1000;
  await assert.rejects(client.deleteAccount(confirmation()), { code: "LOGIN_REQUIRED" });
  assert.equal(client.view(), null);
  assert.ok(calls.every((call) => !call.url.includes("refresh_token") && !call.url.endsWith("qg_delete_parent_account")));
});

test("hiding the page aborts an in-flight operation and prevents stale login from restoring state", async () => {
  let resume;
  const waiting = new Promise((resolve) => { resume = resolve; });
  const { client, calls } = fixture([async () => waiting]);
  const pending = signIn(client);
  client.clear({ keepalive: true });
  assert.equal(calls[0].signal.aborted, true);
  resume(auth());
  await assert.rejects(pending, { code: "SESSION_CLEARED" });
  assert.equal(client.view(), null);
});

test("duplicate deletion calls cannot send competing destructive requests", async () => {
  let resume;
  const waiting = new Promise((resolve) => { resume = resolve; });
  const { client, calls } = fixture([auth(), json({ family_id: FAMILY }), () => waiting, json({ deleted: true })]);
  await signIn(client);
  const pending = client.deleteAccount(confirmation());
  await assert.rejects(client.deleteAccount(confirmation()), { code: "OPERATION_BUSY" });
  resume(json({ family_id: FAMILY }));
  await pending;
  assert.equal(calls.filter((call) => call.url.endsWith("qg_delete_parent_account")).length, 1);
});

test("invalid, oversized, non-UTF8 and non-JSON responses fail without exposing their contents", async () => {
  for (const response of [
    new Response("private html", { headers: { "content-type": "text/html" } }),
    new Response("private invalid JSON", { headers: { "content-type": "application/json" } }),
    new Response(new Uint8Array([0xff, 0xfe]), { headers: { "content-type": "application/json" } }),
    new Response(" ".repeat(65537), { headers: { "content-type": "application/json" } }),
    new Response("{}", { headers: { "content-type": "application/json", "content-length": "65537" } }),
  ]) {
    const { client } = fixture([response]);
    await assert.rejects(signIn(client), (error) => {
      assert.ok(error instanceof AccountPageError);
      assert.equal(error.message, "INVALID_RESPONSE");
      assert.equal(error.cause, undefined);
      return true;
    });
    assert.equal(client.view(), null);
  }
});

test("public frontend has no persistence, analytics, third-party scripts or credential logs", async () => {
  for (const filename of ["account-client.mjs", "app.mjs", "public-config.mjs"]) {
    const source = await fs.readFile(new URL(`../${filename}`, import.meta.url), "utf8");
    assert.doesNotMatch(source, /(?:localStorage|sessionStorage|indexedDB|document\s*\.\s*cookie|console\s*\.)/);
    assert.doesNotMatch(source, /(?:location\s*\.(?:search|hash)\s*=|window\s*\.\s*name\s*=)/);
  }
  const html = await fs.readFile(new URL("../index.html", import.meta.url), "utf8");
  assert.match(html, /form-action 'none'/);
  assert.match(html, /Content-Security-Policy/);
  assert.doesNotMatch(html, /<script[^>]*src=["']https?:/i);
});
