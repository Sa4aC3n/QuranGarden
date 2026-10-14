// Copy only reviewed public assets. This does not register, publish or buy hosting.
import { readFile, writeFile, mkdir, readdir } from "node:fs/promises";
import { dirname, resolve, isAbsolute } from "node:path";
import { fileURLToPath } from "node:url";
import { createHash } from "node:crypto";
import assert from "node:assert/strict";

const webRoot = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const output = process.argv[2];
assert.ok(output && isAbsolute(output), "Provide a separate absolute Site directory");
const siteRoot = resolve(output);
assert.ok(siteRoot !== webRoot && !siteRoot.startsWith(`${webRoot}/`), "Keep deployment output separate from the source");
const publicFiles = ["index.html", "privacy.html", "styles.css", "app.mjs", "account-client.mjs", "public-config.mjs", "_headers", "robots.txt"];
await mkdir(resolve(siteRoot, "dist"), { recursive: true });
const existing = await readdir(resolve(siteRoot, "dist"));
assert.ok(existing.every((name) => publicFiles.includes(name)), "Unreviewed deployment file; inspect it before continuing");
const hashes = {};
for (const name of publicFiles) {
  const body = await readFile(resolve(webRoot, name));
  await writeFile(resolve(siteRoot, "dist", name), body);
  hashes[name] = createHash("sha256").update(body).digest("hex");
}
await mkdir(resolve(siteRoot, ".openai"), { recursive: true });
const manifestPath = resolve(siteRoot, ".openai/hosting.json");
let manifest = {};
try { manifest = JSON.parse(await readFile(manifestPath, "utf8")); }
catch (error) { if (error.code !== "ENOENT") throw error; }
// Never invent/replace an opaque project ID. The owner persists create_site's real ID.
manifest.static = { ...(manifest.static || {}), directory: "dist" };
await writeFile(`${manifestPath}.tmp`, `${JSON.stringify(manifest, null, 2)}\n`);
const { rename } = await import("node:fs/promises");
await rename(`${manifestPath}.tmp`, manifestPath);
await writeFile(resolve(siteRoot, ".gitignore"), ".DS_Store\nnode_modules/\n*.tar\n*.tar.gz\n");
await writeFile(resolve(siteRoot, "README.md"), "# Quran Garden parent privacy and account deletion\n\nReviewed static files live in dist/. No build step, server secrets, visitor database or AI service is required. The account client sends Auth/deletion requests directly to the configured Supabase project using its public application key. Site registration, source synchronization and public HTTPS deployment are separate owner operations; see the main project's privacy publication receipt.\n");
process.stdout.write(`${JSON.stringify({ siteRoot, projectIdPresent: Boolean(manifest.project_id), publicFiles: hashes }, null, 2)}\n`);
