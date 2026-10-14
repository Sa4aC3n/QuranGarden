// Local mocked browser verification. No live account or remote endpoint is used.
import assert from "node:assert/strict";
import { createRequire } from "node:module";
import { readFile, mkdir } from "node:fs/promises";
import { dirname, resolve, extname } from "node:path";
import { fileURLToPath } from "node:url";
import productionConfiguration from "../public-config.mjs";

const { chromium } = createRequire(import.meta.url)("playwright");
const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const screenshotDirectory = "/tmp/qg-account-deletion-web";
const family = "e21c5b23-17bb-4ecb-a5cc-6176b98f0c61";
const otherFamily = "94c1c833-e815-4700-9b26-88c49b902b6f";
const email = "parent@example.invalid";
const publicConfig = 'export default Object.freeze({url:"https://testproject.supabase.co",publishableKey:"sb_publishable_test_public_only_1234567890"});';
// Every request is fulfilled from local files or synthetic responses, before networking.
const origin = "https://qg-account-page.test";
const browser = await chromium.launch({ executablePath: process.env.QG_CHROMIUM_PATH || "/usr/bin/chromium", headless: true });
let completed = 0;

async function check(name, callback) {
  await callback();
  completed += 1;
  process.stdout.write(`PASS ${name}\n`);
}

async function fixture({ originalFamily = family, currentFamily = originalFamily, deleteStatus = 200, configured = true } = {}) {
  const context = await browser.newContext({ viewport: { width: 390, height: 844 } });
  const calls = [];
  let metadataReads = 0;
  const pageErrors = [];
  const page = await context.newPage();
  page.on("pageerror", (error) => pageErrors.push(error.name));
  await context.route("**/*", async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    if (url.origin === origin && url.pathname === "/public-config.mjs") {
      const body = configured ? publicConfig : 'export default Object.freeze({url:"",publishableKey:""});';
      return route.fulfill({ contentType: "text/javascript", body });
    }
    if (url.origin === origin) {
      const path = resolve(root, `.${decodeURIComponent(url.pathname)}`);
      if (request.method() !== "GET" || !path.startsWith(`${root}/`)) throw new Error("Invalid local test resource");
      // Only the mocked fixture substitutes the production project's exact CSP origin.
      // Every request is still intercepted; no real project/account is contacted.
      let body = await readFile(path);
      if (extname(path) === ".html") body = Buffer.from(body.toString().replaceAll(
        productionConfiguration.url, "https://testproject.supabase.co"));
      return route.fulfill({ body, contentType: ({ ".html": "text/html", ".css": "text/css", ".mjs": "text/javascript" })[extname(path)] || "application/octet-stream" });
    }
    if (url.origin !== "https://testproject.supabase.co") throw new Error("Unexpected external destination");
    calls.push({ path: url.pathname + url.search, body: request.postDataJSON(), headers: request.headers() });
    let result;
    let status = 200;
    if (url.pathname === "/auth/v1/token") {
      result = { access_token: "test.access.signature", refresh_token: "discarded-test-refresh", expires_in: 3600,
        user: { id: "af96cfef-fae0-4189-8cc7-9b55b167a455", email, is_anonymous: false } };
    } else if (url.pathname === "/rest/v1/rpc/qg_remote_family") {
      const id = metadataReads++ === 0 ? originalFamily : currentFamily;
      result = id === null ? null : { family_id: id };
    } else if (url.pathname === "/rest/v1/rpc/qg_delete_parent_account") {
      status = deleteStatus;
      result = status === 200 ? { deleted: true } : { message: "PRIVATE_SERVER_DETAIL" };
    } else if (url.pathname === "/auth/v1/logout") {
      return route.fulfill({ status: 204, headers: { "Access-Control-Allow-Origin": "*" } });
    } else throw new Error("Unexpected external path");
    return route.fulfill({ status, contentType: "application/json", headers: { "Access-Control-Allow-Origin": "*" }, body: JSON.stringify(result) });
  });
  await page.goto(`${origin}/index.html`);
  await page.waitForFunction(() => document.getElementById("status").textContent.length > 0);
  return { context, page, calls, pageErrors };
}

async function signIn(page) {
  await page.locator("#language-en").click();
  await page.locator("#email").fill(email);
  await page.locator("#password").fill("synthetic-test-only-password");
  await page.locator("#login-form button").click();
  await page.locator("#delete-section").waitFor({ state: "visible" });
  assert.equal(await page.locator("#password").inputValue(), "");
}

async function confirm(page, familyId = family) {
  await page.locator("#delete-intent").fill("DELETE");
  if (familyId !== null) await page.locator("#family-confirm").fill(familyId);
  await page.locator("#acknowledge").check();
}

try {
  await mkdir(screenshotDirectory, { recursive: true });
  await check("script-free bilingual privacy renders at 320px without credentials or external traffic", async () => {
    const context = await browser.newContext({ viewport: { width: 320, height: 800 } });
    const requested = [];
    await context.route("**/*", async (route) => {
      const url = new URL(route.request().url());
      requested.push(url.pathname);
      assert.equal(url.origin, origin, "Privacy page must not fetch an external service");
      assert.ok(["/privacy.html", "/styles.css"].includes(url.pathname));
      const body = await readFile(resolve(root, `.${url.pathname}`));
      await route.fulfill({ body, contentType: url.pathname.endsWith(".html") ? "text/html" : "text/css" });
    });
    const page = await context.newPage();
    await page.goto(`${origin}/privacy.html`);
    assert.equal(await page.locator("script, input, form, iframe").count(), 0);
    assert.equal(await page.locator("section[lang='ar'][dir='rtl']").count(), 1);
    assert.equal(await page.locator("section[lang='en'][dir='ltr']").count(), 1);
    assert.equal(await page.locator("section[lang='ar'] h2").count(), await page.locator("section[lang='en'] h2").count());
    assert.equal(await page.locator("time[datetime='2026-10-14']").count(), 2);
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
    assert.deepEqual(await page.evaluate(() => [localStorage.length, sessionStorage.length]), [0, 0]);
    assert.deepEqual(await context.cookies(), []);
    await page.screenshot({ path: `${screenshotDirectory}/privacy-ar-mobile.png` });
    await page.locator("nav a[lang='en']").click();
    assert.equal(new URL(page.url()).hash, "#en-title");
    assert.ok(await page.locator("#en-title").isVisible());
    await page.screenshot({ path: `${screenshotDirectory}/privacy-en-mobile.png` });
    assert.ok(requested.includes("/privacy.html") && requested.includes("/styles.css"));
    await context.close();
  });
  await check("unconfigured page blocks sign-in, has no external traffic, switches language and fits 320px", async () => {
    const { page, context, calls, pageErrors } = await fixture({ configured: false });
    assert.equal(await page.locator("#email").isDisabled(), true);
    assert.equal(await page.locator("#password").isDisabled(), true);
    assert.match(await page.locator("#status").textContent(), /لم يكتمل/);
    await page.setViewportSize({ width: 320, height: 800 });
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
    await page.screenshot({ path: `${screenshotDirectory}/pending-ar-mobile.png`, fullPage: true });
    await page.locator("#language-en").click();
    assert.equal(await page.locator("html").getAttribute("dir"), "ltr");
    assert.match(await page.locator("#status").textContent(), /not been set up/);
    assert.equal(calls.length, 0);
    assert.deepEqual(pageErrors, []);
    await context.close();
  });
  await check("configured parent flow requires typed family and intent, then confirms one destructive RPC", async () => {
    const { page, context, calls, pageErrors } = await fixture();
    await signIn(page);
    assert.equal(await page.locator("#delete-button").isDisabled(), true);
    await page.locator("#delete-intent").fill("DELETE");
    await page.locator("#acknowledge").check();
    assert.equal(await page.locator("#delete-button").isDisabled(), true);
    await page.locator("#family-confirm").fill(family);
    assert.equal(await page.locator("#delete-button").isEnabled(), true);
    await page.screenshot({ path: `${screenshotDirectory}/confirm-en-mobile.png`, fullPage: true });
    await page.locator("#delete-button").click();
    await page.waitForFunction(() => document.getElementById("status").dataset.state === "success");
    assert.match(await page.locator("#status").textContent(), /service confirmed deletion/);
    assert.equal(calls.filter((call) => call.path.endsWith("qg_remote_family")).length, 2);
    const deletes = calls.filter((call) => call.path.endsWith("qg_delete_parent_account"));
    assert.equal(deletes.length, 1);
    assert.deepEqual(deletes[0].body, { p_family_id: family });
    assert.equal(deletes[0].headers.authorization, "Bearer test.access.signature");
    assert.equal(await page.locator("#account-email").textContent(), "");
    assert.deepEqual(await context.cookies(), []);
    assert.deepEqual(await page.evaluate(() => [localStorage.length, sessionStorage.length]), [0, 0]);
    assert.deepEqual(pageErrors, []);
    await context.close();
  });
  await check("no-backup account has explicit confirmation and sends null family", async () => {
    const { page, context, calls } = await fixture({ originalFamily: null });
    await signIn(page);
    assert.equal(await page.locator("#family-confirmation").isVisible(), false);
    assert.equal(await page.locator("#no-family-note").isVisible(), true);
    await confirm(page, null);
    await page.locator("#delete-button").click();
    await page.waitForFunction(() => document.getElementById("status").dataset.state === "success");
    assert.deepEqual(calls.find((call) => call.path.endsWith("qg_delete_parent_account")).body, { p_family_id: null });
    await context.close();
  });
  await check("family mismatch refuses deletion and clears private fields", async () => {
    const { page, context, calls } = await fixture({ currentFamily: otherFamily });
    await signIn(page);
    await confirm(page);
    await page.locator("#delete-button").click();
    await page.waitForFunction(() => document.getElementById("status").dataset.state === "error");
    assert.match(await page.locator("#status").textContent(), /No deletion request was sent/);
    assert.equal(calls.some((call) => call.path.endsWith("qg_delete_parent_account")), false);
    assert.equal(await page.locator("#account-email").textContent(), "");
    assert.equal(await page.locator("#family-confirm").inputValue(), "");
    await context.close();
  });
  await check("pagehide clears session and typed private fields and requests local sign-out", async () => {
    const { page, context, calls } = await fixture();
    await signIn(page);
    await confirm(page);
    await page.evaluate(() => window.dispatchEvent(new Event("pagehide")));
    assert.equal(await page.locator("#delete-section").isVisible(), false);
    assert.equal(await page.locator("#account-email").textContent(), "");
    assert.equal(await page.locator("#delete-intent").inputValue(), "");
    await page.waitForTimeout(50);
    assert.ok(calls.some((call) => call.path === "/auth/v1/logout?scope=local"));
    await context.close();
  });
  await check("failed destructive response is uncertain, never retried, and never displays backend details", async () => {
    const { page, context, calls } = await fixture({ deleteStatus: 500 });
    await signIn(page);
    await confirm(page);
    await page.locator("#delete-button").click();
    await page.waitForFunction(() => document.getElementById("status").dataset.state === "error");
    assert.match(await page.locator("#status").textContent(), /could not confirm the deletion result/);
    assert.doesNotMatch(await page.locator("body").textContent(), /PRIVATE_SERVER_DETAIL/);
    assert.equal(calls.filter((call) => call.path.endsWith("qg_delete_parent_account")).length, 1);
    assert.equal(await page.locator("#account-email").textContent(), "");
    await context.close();
  });
  process.stdout.write(`${completed} mocked browser checks passed. Screenshots: ${screenshotDirectory}\n`);
} finally {
  await browser.close();
}
