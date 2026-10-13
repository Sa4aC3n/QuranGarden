# Family challenge UI integration — 13 October 2026

This is source integration evidence; native Android CI, installed-device flows and authenticated two-device acceptance remain separate checks. The original product contracts are unchanged. No APK/AAB or live service was created.

## Activated flows

The parent page prepares optional local-family challenges with a 7/14-day duration, an actual credited-review or verified-passage focus, and a goal of 1–28. Setup, alias consent/invitation, goal edits before acceptance, revocation and cancellation each show an immutable action summary followed by fresh parent PIN verification. The pending action binds its child, persisted family identity, security and family epochs, UUID mutation/consent identities, nonce and monotonic expiry. Both the UI owner and the Room transaction recheck authorization; no child callback asserts a parent role.

The selected child’s garden shows only their own invitations. Children can accept the displayed current goal, decline, or leave. Invited/exited children do not receive other aliases or progress. Active participants see private alias-only verified progress with equal completion treated equally; there is no public board or cross-family invitation delivery. The repository derives contributions from actual stored engine credit and verified passage evidence, not a UI score or a listening/practice timer. Atomic automatic collection is owned by the persistence integration; a manual retry selects the same durable evidence and cannot create credit.

Private board projections stay in dedicated parent/child panel models; full ledgers and evidence stores stay in the repository/controller. If later profile edits or restore make an approved alias collide with a real name, its child-visible alias and the shared board are held. The child keeps their bound decline/leave controls. Parent revocation remains available after the challenge ends. Explicit optional-sharing capacity deferral displays that actual learning is saved while the board may be behind; it does not display invented progress or make a cosmetic failure fatal.

Back, background, child switching, restored/synchronized family state and revoked authorization invalidate pending family operations. Source/reading/reward/customization callbacks also treat an open reviewed-content card as a blocking overlay.

## Related source wiring

The reviewed-library panel is wired into the garden and learning pages. Its card dialog uses current lifecycle, child, age, language and epoch checks. The four reviewed-content actions delegate to the trusted content controller. Its current admissible human-reviewed library remains empty; these controls do not mark unreviewed content approved or fabricate religious cards. The garden now renders the existing age-aware session suggestion panel.

Parent session expiry is tied to the actual granted deadline. Cancelling an unrelated PIN gate no longer disables the scheduled expiry by changing the operation generation. A newer or revoked grant still prevents an obsolete timer from changing parent state.

## Verification

- Source baseline safety, resource XML parsing/key parity and diff whitespace checks pass.
- Standalone cached Kotlin 2.2.10/JUnit/coroutine virtual-time execution: four parent-expiry regression cases pass. Local evidence is `/tmp/qg-parent-expiry-check`; this is not native Android or device acceptance.
- Five new immutable parent-consent/access guard cases and four private projection/alias/withdrawal cases are written for the later native source CI. Their execution is not claimed here.
- The native source pipeline must compile shared Android/controller integration, run Room/migration/snapshot tests and lint/R8 before this batch is promoted to main.
