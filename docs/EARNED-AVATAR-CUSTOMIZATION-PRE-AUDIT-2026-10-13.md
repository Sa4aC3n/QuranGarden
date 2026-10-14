# Earned avatar customization — activation audit

The user authorized finishing the remaining application features without creating another APK or AAB. This narrow addition addresses REQUIREMENTS #42 and the earned-avatar part of contract gap G05. The original requirements, spec kit and master prompt remain unchanged.

## Inspected baseline

The local Git HEAD is `58ef36c3294d7324e97e9212d1e427bbb81fc208`; it is an old workspace index rather than the current publication base. The root publication owner supplies the actual checked GitHub main reference. Git status contains the ongoing reader/playback source batch and earlier published source as untracked files, so this change does not reset, clean or stage that work.

`GardenCustomization.resolve` already validates child ownership, exact saved-unlock rule identities and thresholds, and immutable earned inventory. Its selection is persisted in Room, included in portable backups and displayed on the garden map. Existing tests cover unearned/unknown choices, another child's inventory, stale requests, clearing, and historical unlocks during care. Those behaviors are retained.

`SelectedChildAvatar` currently renders one of four parent-chosen local presets. It does not show the child's selected earned item. The Garden and Bag pages already show `GardenCustomizationPanel`, but the chooser has no avatar preview. A second storage table, a second award system, new earned rules, religious artwork or another animation system are unnecessary.

## Implementation map

1. Add a small private presentation resolver that accepts the live child and an already validated earned-customization view. It returns no accessory for a mismatched owner, missing selection or unavailable restored selection.
2. Add a static avatar frame/badge component using the existing four preset glyphs and the selected earned decoration. Provide one translated TalkBack description; keep all religious text separate. There is no motion or sound to reduce.
3. Show the same saved selection in the existing Bag/Garden chooser with an avatar preview and clear Arabic/English labels explaining that the choice decorates both the garden and avatar. Preserve the existing guarded persistence callback and reset option.
4. Coordinate the existing avatar and Screen call sites with their current reader-batch owner. Focus mode suppresses the avatar preview as it already suppresses the Garden header avatar.
5. Add ownership/unavailable-selection tests for the resolver. Native compilation and source-only CI belong to the root publication batch; installed-device, TalkBack and large-font checks remain separate evidence.

No schema, portable version, learning state, reward grant, religious payload, source approval, network service or packaging task changes in this addition.

## Component verification

The standalone cached Kotlin compiler and JUnit runner passed four presentation tests: correct live owner, unavailable restored selection despite large display counts, removed/unknown inventory without rewriting the saved choice, and clearing/missing projection without an automatic replacement. This is component evidence, not Android, Compose or installed-device acceptance. XML parsing and Arabic/default/English resource-name parity passed.

The root assigned the existing `SelectedChildAvatar` and both `GardenCustomizationPanel` call-site changes to this addition, coordinated with the reader UI owner. The Garden header now uses the earned avatar component; both the Garden and Bag choosers preview the actual current child's preset and saved earned selection. Focus mode suppresses both the header avatar and chooser previews. All eligibility and storage rules remain in the existing customization subsystem. Root source-only CI and installed-device checks are still separate pending acceptance.
