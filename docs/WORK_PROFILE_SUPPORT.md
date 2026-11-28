# Work profile support: current implementation

Based on upstream `main` / `0.1.6-beta.1`. No PR, push or release has been published.
The work was AI-assisted and needs maintainer review and additional device testing.

## Whole-profile No-VPN mode

Open Applications, select a discovered Work profile, and enable **whole-profile
No-VPN mode**. The confirmation explains that every application in that profile is
paused/resumed together. Only LOCAL (No VPN) assignments are compatible; existing
conflicting assignments prevent enablement, and new conflicts are rejected.
Unassigned applications are also affected by the profile pause.

Before Anubis starts its VPN, it pauses enabled profiles using Shizuku-wrapped
`IUserManager.requestQuietModeEnabled`, verifies the quiet flag and confirms the
user has stopped. After confirmed VPN disconnection it restores only pauses in its
own persistent journal. An already-paused user/Shelter profile is not claimed and
will not be automatically resumed. Failed or cancelled VPN startup can retain a journal-owned pause for safe retry
through VPN-off controls or Recovery. Policy preferences and the pause journal survive
process recreation and APK updates. A paused profile must be restored before its
policy can be disabled. Recovery restores journal-owned profile pauses only while
VPN is off; failures remain retryable.

Normal Work launches use Android `LauncherApps.startMainActivity` with the explicit
UserHandle, not shell `startActivityAsUser`. This works despite the emulator's
`no_debugging_features` owner restriction. Apps hidden by Shelter remain hidden;
there is no automatic Shelter unhide operation or Shelter-specific dependency.
Locked profiles may still need user credential confirmation. No root, profile-owner
transfer, profile recreation or data clearing is involved.

## Identity, persistence and safety

`AppIdentity` stores package, Android user ID and persistent serial. Room v4 uses
all three as the key. The non-destructive v3 migration binds legacy entries to the
process's original user; existing preference-backed VPN and automation settings
remain intact. Keyed shortcuts, batch selection, uninstall handling and recovery
retain identity and reject removed/replaced profiles.

Per-app freeze ownership is journaled before mutation and restores the exact
original enabled state. Apps disabled before journaling are not automatically
enabled. Legacy frozen apps cannot be safely attributed to Anubis; restore those
manually in their existing manager first. Removed/recreated profiles never receive
old operations through user-ID reuse. System components, launchers, profile owners,
Anubis, Shizuku and active VPN clients remain protected from ordinary freezing.

Applications uses stacked Main/Work and User/System tabs, with no All option.
Counts and search apply to the selected profile. The Work tab explains profile
isolation, owner restrictions and whole-profile control. In enabled whole-profile
mode, tapping a Work app toggles its No VPN assignment. Android user badges are
applied where icons can be loaded.

Settings -> Language uses a standard labeled dropdown to switch English/Russian,
including errors, status messages and profile labels. Both languages are bundled.
Android 13+ uses native application locales; older versions recreate the Activity
with a saved language. The selected language survives process restart.

Configuration JSON exports retain serial-aware app groups. Whole-profile mode is
currently a device-local preference, retained on update but not included in JSON
exports. Imports that conflict with an enabled profile policy are rejected before
clearing groups. Version 1 imports remain scoped to the process user.

## VPN scope and compatibility

Personal VPN state is never substituted for Work VPN state. Shell is denied the
CONTROL_VPN and NETWORK_STACK APIs tested on this emulator. Before a foreign-profile
launch, Anubis instead queries the existing Shizuku diagnostic service with
`dumpsys vpn_management`, strictly matches the target user section and reads its
current `Active vpn type`. Historical log entries and another profile are never
used as a fallback. Unsupported formats fail closed. A bounded retry handles the
observed VPN-manager initialization race after profile resume. The profile is
re-paused if a whole-profile local launch cannot verify its target VPN state.

This diagnostic format is verified only on the current Android 16 emulator. Older
Android/OEM formats may need adapters. The result describes an active profile VPN;
it does not prove tunnel health or per-app inclusion under split tunneling.
Independent Work VPN startup/monitoring remains unsupported. The new mode is for
an entire Work profile that should remain inactive while the Anubis-profile VPN is
on. It cannot combine conflicting per-app policies in that profile.

The existing background-monitoring setting and master pause still govern reactions
to VPN changes made outside Anubis. Explicit Anubis VPN startup always applies the
profile pause first. Reactions to an externally started VPN occur after detection;
this cannot provide the same ordering guarantee as starting VPN through Anubis.

Per-app shell disable/force-stop may remain blocked by the owner; whole-profile
control does not remove that restriction. No Shelter APIs or owner policies are
changed. Separate Shelter integration would be needed for selective owner-backed
hiding/unhiding.

## Verification on 2026-11-28

- Untouched upstream snapshot: debug build passed earlier.
- Feature build: debug APK, instrumentation APK and 12 JVM identity/policy/parser
  tests passed. Android lint: 0 errors, 21 warnings.
- Emulator API 36: Personal (0/0) and Work (10/10) discovered and enumerated.
- Real Room v3 migration, independent same-package policies, serial matching and
  targeted deletion passed. Pre-disabled Personal CheckVPN remained disabled.
- Whole-profile mode rejected incompatible groups in both directions.
- Pausing confirmed Work stopped; preferences and pause ownership survived manager
  recreation. Local launch and ShortcutActivity resumed the owned pause and opened
  Work CheckVPN through LauncherApps.
- Actual v2rayNG activation left Work paused. Local launch disconnected the real
  VPN, resumed Work and launched the app. User-owned pauses were not claimed or
  resumed. Original active profile, serial, owner restriction and test assignment
  were restored afterward.
- Repeated `adb install -r` updates preserved the test installation. The signed
  release remained installed separately.
- No physical phone was accessed. Boot code was updated but an actual reboot,
  locked-profile credentials and other Android/OEM versions remain unverified.
- Independent Work VPN routing and end-to-end network leak tests remain unverified.

## Build and run

Use JDK 17/21 and SDK 34:

```
gradlew.bat assembleDebug testDebugUnitTest assembleDebugAndroidTest lintDebug
```

Debug package: `sgnv.anubis.app.workprofile`. It installs beside the release and
updates with the same debug key using `adb install -r`. Debug-only probes are
DUMP-protected and excluded from release/nightly.

Development emulator integration (do not run mutation on a primary phone):

```
adb -s emulator-5554 shell am instrument -w -e mutate true sgnv.anubis.app.workprofile.test/sgnv.anubis.app.ProfileIntegration
```

This test requires authorized Shizuku, an active/unlocked Work profile, enabled
Work CheckVPN, no pre-enabled whole-profile mode, and configured v2rayNG. It cycles
the profile and VPN, modifies temporary CheckVPN group assignments, and restores
its test configuration. Personal apps already disabled are preserved.

## Manual acceptance

1. Applications -> select Work -> enable whole-profile No-VPN mode. Conflicting
   groups must produce an error rather than silently changing assignments.
2. Assign Work CheckVPN to No VPN. Enable VPN from Anubis: the entire Work profile
   must pause before VPN is reported active.
3. Open Work CheckVPN from Home or its pinned shortcut: VPN must disconnect, Work
   must resume, and the Work instance must open. All available Work apps can run
   after resume, including apps not assigned to Anubis groups.
4. Pause Work yourself in Android/Shelter. VPN controls and Recovery must not claim
   or automatically resume that pre-existing pause.
5. Update the APK without clearing data. Verify profile mode, groups and recovery
   ownership persist. Test Recovery with VPN active: it must retain paused profiles
   and show an error. Disconnect VPN and retry.
6. Verify actual startup/routing with CheckVPN, external-VPN monitoring, reboot,
   Shizuku reconnect and locked-profile behavior on disposable test devices.

## Main changed areas

ProfileAccess handles user discovery, quiet transitions, diagnostic VPN checks and
LauncherApps. ProfilePolicyManager owns opt-in policies and pause recovery.
ProfilePolicyRules and ProfileVpnSnapshot have JVM tests. The orchestrator, boot
handler, recovery, Applications controls, group assignment and backup conflict
validation integrate the new mode. Per-package freeze ownership remains separate
from profile pause ownership.

The separate CheckVPN source changes from the previous phase remain outside the
Anubis repository. Its startup probe logs under `CheckVPN.Startup`; an actual Work
startup/routing log remains to be verified.

## UI and language verification

The final UI build, instrumentation APK, 12 JVM tests and read-only profile
integration passed on the API 36 emulator. Lint has 0 errors and 36 warnings. English and Russian
were switched through Settings and inspected on Home, Applications and Settings.
The final Russian Work screen has Main/Work tabs above User/System tabs, no All
options, translated profile labels, and a compact explanation with a pause switch.
A force-stop/restart retained Russian. Work CheckVPN toggled unassigned/No VPN and
its original No VPN assignment was restored. Profile data and mode were preserved.

Manual UI acceptance on your device:

1. Applications: switch Main/Work and User/System; each list and count should match
   the selected profile and app type.
2. Work: read the short explanation; only enable whole-profile control if every
   Work app may be paused together. With that mode enabled, app taps should toggle
   No VPN membership rather than cycle through unsupported groups.
3. Settings -> Language: select English or Russian, open the other screens and
   restart Anubis. Labels should consistently use the chosen language.

Pre-Android-13 language switching and physical-device/OEM layouts remain untested.

Language dropdown follow-up: debug build passed; the dropdown opened and switched
Russian -> English -> Russian through the emulator UI. No profile or VPN policy
behavior changed. Performance with 30 Work apps has not been measured.


## Shelter launch bridge (local follow-up)

Hidden Work apps in No VPN delegate to the verified Shelter profile owner after
the existing VPN-off and profile-resume checks. Personal Shelter receives
PUBLIC_UNFREEZE_AND_LAUNCH for the selected package and handles unhide, launch and
its own auto-freeze registration. Anubis waits for package visibility and reports
a localized timeout error. Visible apps keep the LauncherApps path. The bridge
requires a single managed profile belonging to the current parent user.

With explicit user authorization, the emulator Zindan profile was replaced by
standard F-Droid Shelter 1.9.1 (445), user 11. CheckVPN was cloned and frozen through
Shelter. Instrumentation passed hidden-package lookup, serial rejection and the
actual Anubis ShortcutActivity handoff. Work CheckVPN became visible and foreground.
VPN was already off. VPN-on pause/resume with this replacement profile, screen-lock
auto-freeze and physical-device NFC remain unverified.

Build the targeted test with assembleDebugAndroidTest -PshelterIntegration.
Install its APK, then run the instrumentation component
sgnv.anubis.app.workprofile.test/sgnv.anubis.app.ShelterLaunchIntegration.
Freeze Work CheckVPN through Shelter before each test.


## Launcher controls and group shortcut queue (local follow-up)

Settings -> Home screen shortcuts pins normal launcher icons for VPN toggle,
Anubis pause/resume and Freeze Shelter, then VPN. The control activity is private.
Android's shortcut service can invoke it as the publishing app. Its pause control
was pinned and invoked successfully from the emulator launcher.

The Shelter control requests PUBLIC_FREEZE_ALL on the personal Shelter instance,
then presents a Start VPN confirmation. The request freezes Shelter's auto-freeze
list. Shelter exposes no completion acknowledgment for this operation, so fully
automatic VPN startup after confirmed batch completion is not implemented.
The ordinary VPN toggle retains its previous behavior. Whole-profile protection,
when enabled, still affects every Work app.

On Shelter 1.9.1, only CheckVPN was added to the auto-freeze list. The new shortcut
made it hidden while an unlisted Contacts app remained visible. VPN stayed off
until confirmation. Cancel returned without starting VPN. CheckVPN was restored
through Shelter's unfreeze-and-launch command.

Home group headers offer Add shortcuts. The queue follows the visible group list,
requests one pin at a time and advances on launcher confirmation. Cancelled
requests can be retried or skipped. The emulator launcher confirmed a shortcut
and the queue advanced from 1/3 to 2/3. Android still asks users to approve each pin.

Widgets now request one launcher cell, stack icon and label vertically, and limit
the label to one ellipsized line. Final shape and cell dimensions depend on the
launcher. Normal pinned control shortcuts use the launcher's usual app icon size.
Existing widgets remain supported.

Debug/release builds and 12 JVM tests passed. Debug lint has no errors.
Signed optimized APK installation and startup passed on the emulator. The complete
new Shelter-confirmation-to-real-VPN-start flow and OEM widget sizing remain
unverified on physical hardware.
