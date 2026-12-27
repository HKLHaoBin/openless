# Shared control source adapter

This describes only the earlier local subset, not the separately linked #45
modules in [README](README.md). The subset is not proof of library adoption.

Verified HKLHaoBin/mochi-compose commit `afc2511e2d3527916d25bea641d1f724f47b3d1b`,
tree `4b0c26fe7b31073a9ad03fdc24a0bb2e0d04156a`. Git blob IDs and repo-relative paths:

```text
4b0c26fe7b31073a9ad03fdc24a0bb2e0d04156a  mochi-compose tree
25ee6810336be2bab00d489fed078b41e8ddfd10  mochi-compose/src/main/java/ui/feice/mochi/basic/Text.kt
b26c3566be26acdefbd373984537e714bd6406fd  mochi-compose/src/main/java/ui/feice/mochi/basic/MochiButtonDefaults.kt
53c23f39dfd3b566daac66ea495e75564477bea8  mochi-compose/src/main/java/ui/feice/mochi/basic/MochiButton.kt
27376d88d41658cddcd4079d0b2544af7f0bfd58  mochi-compose/src/main/java/ui/feice/mochi/basic/MochiSearchBar.kt
51ac41bf754c73f231b1fc337034f72af1c691aa  mochi-compose/src/main/java/ui/feice/mochi/basic/MochiFloatingActionButton.kt
c03c83a9242abe8fa4d5e97ac4972eeb0579fd55  mochi-compose/src/main/java/ui/feice/mochi/basic/MochiSegmentedControl.kt
8e4f734adad4edd924999ada3761af05ed8e3097  mochi-compose/src/main/java/ui/feice/mochi/basic/MochiTextField.kt
d645695673349e3947e8e5ae42332d0ac3164cd7  LICENSE
8cf11c18d23a7e141496352b5d1efcb152d258cc  THIRD_PARTY_NOTICES.md
```

## Production paths and modifications

- ComposeMochiShell → SettingsRoute → OpenLessSemanticButton (Save settings)
  and OpenLessSearchField. In designsystem/mochi/MochiMeasuredText.kt,
  Text / MochiMeasuredText use explicit product styles, not theme locals or
  crossfades. MochiScaleAutoSize.getFontSize and hasAutoSizeOverflow retain
  exact-size probing, the minimum probe, half-sp binary search, ellipsized
  line detection and final layout cache correction. Apply ButtonTextMinFontScale
  (80%) to plain labels and, locally, hints. Explicit multiline labels wrap
  without shrinking. The editor value never passes through autosizing.
- In designsystem/mochi/MochiControls.kt, MochiButtonContent takes the
  centered content path from MochiButtonImpl, replacing group padding and
  the single-line local with product padding and an explicit label policy.
  Custom RowScope content bypasses the label path entirely. MochiSearchDecoration
  adapts MochiSearchBar's center-start overlapping empty hint and input;
  no extra editor, requester, icons or fade. The hint clears only its own
  semantics. The caller modifier and accessible name stay on BasicTextField.
- ComposeMochiShell → GlobalDockAndFab → GlobalNavigationFab uses both the
  custom menu row and OpenLessFloatingActionButton. Modifier.mochiAction
  shares MochiFloatingActionButton's solid enabled/disabled container and
  press-dependent shadow selection with the ordinary button. Instead of
  flex, custom shadow rendering or continuous interpolation, a single
  Foundation clickable supplies press state to a 0/2 dp layer. Flat/forced
  colors and reduced motion suppress lift. Busy actions are disabled and
  expose indeterminate progress without a frame loop. The product keeps
  its focus border, touch sizes, centered BoxScope slot and solid fallback.

The module's main resources include META-INF/openless-mochi/LICENSE.txt and
NOTICE.txt (attribution, changes and source IDs). For this older subset alone, no glass engine, proprietary curves, shaders, backdrop, overscroll,
icons, sounds, fonts, dictionaries or other assets are included. Recheck
notices and blobs before updating. Replace the internal calls in
OpenLessDesignSystem.kt to remove this subset without changing callers.

MochiSourceAdapterContractTest guards production wiring and isolation at
source level. Compilation, package inspection, performance, visual and
assistive-technology behavior require separate verification.
