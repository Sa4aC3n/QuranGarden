import { handlePublicPage } from "./handler.mjs";

// Public, read-only information. No Auth/admin client, database access, secrets,
// request-body parsing, credential collection, logging or outgoing requests.
Deno.serve(handlePublicPage);
