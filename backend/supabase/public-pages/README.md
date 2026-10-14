# Public privacy and deletion-request resources

These resources are deployed through the existing Supabase Free project as read-only UTF-8 plain text. The selected host rewrites HTML on its default domain; this implementation intentionally serves readable text and uses no paid custom domain. It is separate from the retained, unpublished browser sign-in/deletion UI in `../web/index.html`.

Public policy: `https://xdcizsngjmdcqnajsdwk.supabase.co/functions/v1/qg-public-pages/privacy`

Public deletion requests: `https://xdcizsngjmdcqnajsdwk.supabase.co/functions/v1/qg-public-pages/delete-account`

The deletion resource offers the developer-supplied support email as an outside-app request pathway, with ownership verification, scope and local/exported-copy limits. Opening it sends no email and performs no account operation. Support must actually process verified requests; deployment of instructions alone does not prove email delivery or completed deletion. Direct authenticated deletion in the Android parent area remains available.

The function has no secrets/environment access, Auth/admin client, database connection, request-body handling, logging or outbound requests. JWT verification is disabled only for these explicitly requested public information routes. Nonread methods are rejected. Existing Auth and family RPC security are unchanged.

`pages.mjs` is generated from the bilingual canonical policy HTML and `delete-account.txt`:

```sh
python3 tools/prepare_public_policy.py --root .
node backend/supabase/public-pages/handler.test.mjs
```

Local route checks do not establish public HTTP. The `Public information resources` workflow independently fetches the real unauthenticated URLs, checks exact UTF-8 bytes/security headers and read-only routing, and saves its JSON evidence. Record the real function version and successful workflow before claiming hosted acceptance.

Free-plan creation cost verified14 October2026: the existing organization is `free/tier_free`; the current official plan includes500,000 Edge Function invocations and no function creation charge. No project, domain, paid tier/add-on or storage resource is provisioned. Limits still apply. References: [pricing](https://supabase.com/pricing), [function limits](https://supabase.com/docs/guides/functions/limits), [Google deletion request pathways, including customer-service email](https://support.google.com/googleplay/android-developer/answer/13327111).
