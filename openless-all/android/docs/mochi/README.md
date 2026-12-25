# Mochi Android source dependency (#45)

The catalog pins HKLHaoBin/mochi-compose at `d4ce710a7ef128a331c18bc948f6d631cc10f5a6`.
`:stageMochi` needs Git and HTTPS on a cold cache. It fetches the exact object into
an external bare cache and exports only both complete main sets, consumer rules,
stability configuration and notices. No JitPack, Maven Mochi binary, local checkout,
example, IME data or fork build script participates. Offline needs a populated cache.

MainActivity (explicit debug Compose candidate only) → ComposeMochiShell →
OpenLessTheme → :mochi-adapter MochiRoot → MochiTheme. PrimaryContent →
GlobalDockAndFab → GlobalNavigationFab → OpenLessFloatingActionButton slot →
OpenLessFabIcon → MochiFabGlyph → MochiLucideIcon (`plus`, tinted with the theme's
onPrimary). The shell keeps the underlying FAB collapsed while FabPortal owns
its menu. The button retains its 56dp target, localized label, enabled state and
ToggleFab intent; the decorative icon adds no focus or click. No host navigation,
edge-to-edge, Views rollback or native capability changes. See [compatibility](COMPATIBILITY.md).

Pending authorized verification: inspect :app:dependencies for debugCompileClasspath
and debugRuntimeClasspath, compile and run the contract tests, inspect every DEX
for actual definitions/calls and APK assets/notices, then compare device behavior
and visuals. No build or distribution approval is implied by these source checks.
