import { privacyText, deletionText } from "./pages.mjs";

export const publicOrigin = "https://xdcizsngjmdcqnajsdwk.supabase.co/functions/v1/qg-public-pages";
const headers = Object.freeze({
  "Content-Type": "text/plain; charset=utf-8",
  "Content-Security-Policy": "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
  "X-Content-Type-Options": "nosniff",
  "X-Frame-Options": "DENY",
  "Referrer-Policy": "no-referrer",
  "Cache-Control": "no-store",
  "X-Robots-Tag": "noindex",
});

export function handlePublicPage(request) {
  const method = request.method;
  if (method !== "GET" && method !== "HEAD") {
    return new Response("Method not allowed\n", { status: 405, headers: { ...headers, Allow: "GET, HEAD" } });
  }
  const url = new URL(request.url);
  if (url.search) return new Response("Query parameters are not accepted\n", { status: 400, headers });
  const normalized = url.pathname.replace(/\/+$/, "");
  const path = normalized.startsWith("/functions/v1/") ? normalized.slice("/functions/v1".length) : normalized;
  const pages = new Map([
    ["/qg-public-pages/privacy", privacyText],
    ["/qg-public-pages/delete-account", deletionText],
    ["/qg-public-pages", `Quran Garden: Memorize & Review | روضة القرآن: حفظ ومراجعة\n\najilika technologies\n\nPrivacy policy / سياسة الخصوصية\n${publicOrigin}/privacy\n\nRequest account deletion / طلب حذف الحساب\n${publicOrigin}/delete-account\n`],
  ]);
  const body = pages.get(path);
  if (body === undefined) return new Response("Not found\n", { status: 404, headers });
  return new Response(method === "HEAD" ? null : body, { status: 200, headers });
}
