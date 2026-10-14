import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { handlePublicPage, publicOrigin } from "../functions/qg-public-pages/handler.mjs";
import { privacyText, deletionText } from "../functions/qg-public-pages/pages.mjs";

let passed = 0;
async function check(name, action) { await action(); passed++; console.log(`PASS ${name}`); }
const request = (path, options) => new Request("https://xdcizsngjmdcqnajsdwk.supabase.co" + path, options);

await check("unauthenticated exact policy in both gateway path forms", async () => {
  for (const path of ["/qg-public-pages/privacy", "/functions/v1/qg-public-pages/privacy"]) {
    const result = handlePublicPage(request(path));
    assert.equal(result.status, 200);
    assert.equal(await result.text(), privacyText);
  }
});
await check("bilingual deletion resource offers an outside-app email request", async () => {
  const result = handlePublicPage(request("/qg-public-pages/delete-account"));
  assert.equal(result.status, 200);
  assert.equal(await result.text(), deletionText);
  for (const value of ["ajilika.tec@gmail.com", "دون إعادة تثبيت", "without reinstalling", "does not mean deletion has completed", "بيانات التطبيق على الأجهزة"]) {
    assert.ok(deletionText.includes(value), value);
  }
});
await check("read-only endpoint refuses account-changing methods", async () => {
  for (const method of ["POST", "PUT", "PATCH", "DELETE", "OPTIONS"]) {
    const result = handlePublicPage(request("/qg-public-pages/delete-account", { method }));
    assert.equal(result.status, 405);
    assert.equal(result.headers.get("Allow"), "GET, HEAD");
  }
});
await check("HEAD sends headers without policy body", async () => {
  const result = handlePublicPage(request("/qg-public-pages/privacy", { method: "HEAD" }));
  assert.equal(result.status, 200);
  assert.equal(await result.text(), "");
});
await check("no input reflection for missing routes or query parameters", async () => {
  const missing = handlePublicPage(request("/qg-public-pages/account/private-detail"));
  assert.equal(missing.status, 404);
  assert.ok(!(await missing.text()).includes("private-detail"));
  const query = handlePublicPage(request("/qg-public-pages/privacy?email=private-detail"));
  assert.equal(query.status, 400);
  assert.ok(!(await query.text()).includes("private-detail"));
});
await check("plain UTF-8 responses disable active content and framing", async () => {
  const response = handlePublicPage(request("/qg-public-pages/privacy"));
  assert.equal(response.headers.get("Content-Type"), "text/plain; charset=utf-8");
  assert.equal(response.headers.get("X-Content-Type-Options"), "nosniff");
  assert.equal(response.headers.get("X-Frame-Options"), "DENY");
  assert.ok(response.headers.get("Content-Security-Policy").includes("default-src 'none'"));
  assert.equal(response.headers.get("Cache-Control"), "no-store");
});
await check("policy includes matched current provider and both languages", async () => {
  assert.ok(privacyText.includes("سياسة خصوصية روضة القرآن"));
  assert.ok(privacyText.includes("Quran Garden: Memorize & Review privacy policy"));
  assert.ok(privacyText.includes("Supabase Edge Functions"));
  assert.ok(!privacyText.includes("OpenAI ChatGPT Sites hosts"));
  assert.ok(!privacyText.includes("<script"));
});
await check("index links only published-information paths and no privileged runtime exists", async () => {
  const result = handlePublicPage(request("/qg-public-pages/"));
  const text = await result.text();
  assert.ok(text.includes(publicOrigin + "/privacy"));
  assert.ok(text.includes(publicOrigin + "/delete-account"));
  const source = readFileSync(new URL("../functions/qg-public-pages/index.ts", import.meta.url), "utf8")
    + readFileSync(new URL("../functions/qg-public-pages/handler.mjs", import.meta.url), "utf8");
  assert.ok(!/Deno\.env|process\.env|fetch\s*\(|console\.|createClient|request\.json|request\.text/.test(source));
});
console.log(`${passed}/${passed} public-resource checks passed; no live HTTP or account operation executed.`);
