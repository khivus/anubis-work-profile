# Profile-aware application management

## Status

Development implementation based on upstream `617b016` (`main`, which contains
`0.1.6-beta.1`). No upstream PR or release has been published. AI-assisted
implementation; human review and unrestricted work-profile testing are required.

Android 16 emulator testing confirms discovery and package enumeration for the
existing Personal and Shelter Work profiles. The Work profile enforces
`no_debugging_features`; Android rejects shell-identity force-stop and activity
launches for that profile. Anubis displays the restriction and refuses mutations.
This build cannot freeze or launch applications in that particular profile while
its owner enforces that policy. It does not alter owner policies or require root.

## Architecture and data

- `AppIdentity` combines package name, Android user ID, and persistent user serial.
  Serial numbers prevent an old entry from targeting a recreated profile with a
  recycled ID. No profile ID is hardcoded.
- Room version 4 uses `(packageName, userId, userSerial)` as the primary key.
  Migration 3 -> 4 assigns legacy rows only to the process's original Android user.
  Existing groups and preference-backed VPN/automation settings are retained.
  Unknown database versions fail rather than destroying configuration.
- UI selection, orchestration and shortcut extras carry `AppIdentity.key`, encoded
  as `userId:serial:package`. Raw legacy packages resolve only to the process user.
  Binder calls receive the decoded package and explicit target user.
- `ProfileAccess` uses Shizuku-wrapped IUserManager, IPackageManager and
  IActivityManager. Installed-application queries handle pre-33 integer flags and
  Android 33+ long flags. User enumeration adapts to the available boolean
  `getUsers` overload. Profiles expose type, name, serial, lifecycle state and
  owner-enforced shell restrictions. No shell commands are added for profile ops.
- Applications and Home actions distinguish copies by profile. Applications has
  profile filtering and User/System/All app tabs; User apps remains the default.
  Icons use Android user badging where the platform can load them.
- Pinned shortcuts retain the complete identity. Old unqualified shortcuts stay
  scoped to the process user. A keyed shortcut without a managed entry is rejected.
  URL links without a profile continue to target only the process user.
- Configuration export version 2 stores complete keys. Version 1 imports bind only
  to the process user. Malformed identities are rejected before REPLACE begins.
  Profile identities in backups are device-local; there is no automatic rebinding
  to another device/profile.

## Freeze ownership and recovery

Anubis synchronously journals the original enabled state before changing it.
Recovery restores that exact state, including DEFAULT versus explicitly ENABLED.
Externally disabled applications are neither claimed nor automatically enabled.
Failures retain journal entries for retry, including removed group memberships.
Recovery reports partial errors and preserves failed group entries.

No ownership journal existed in upstream. Previously disabled applications cannot
be safely attributed to Anubis rather than Shelter or the user. Such applications
must first be restored manually in their existing manager. Reinstalling without
app data loses the journal; this build intentionally does not enable every disabled
application as a recovery fallback. Another manager using the identical
DISABLED_USER setting after Anubis froze an app cannot be independently identified
by Android's enabled-state API; simultaneous management should be avoided.

System applications, profile owners, launchers, Anubis, Shizuku, known VPN clients,
the configured VPN client, and the detected active VPN client are protected from
ordinary freezing. The existing deliberate idle-freeze path can freeze an inactive
configured VPN client, with the other protections still applied.

## VPN scope and limitations

The existing VPN control stack remains scoped to the profile containing Anubis.
Custom VPN-client selection is limited to that profile to avoid choosing a Work
copy and accidentally controlling a Personal counterpart.

Group freeze batches carry profile keys. No-VPN launches in another profile also
require that profile's VPN configuration to be absent. VPN-required launches in
another profile require its own VPN configuration. If the hidden VPN API is
unavailable or access is denied, launch fails with an error; a VPN visible in the
Anubis profile never substitutes for verification in the target profile.

Automatic VPN monitoring still observes the Anubis profile. Independent VPN
transitions in another profile are not monitored or orchestrated. A returned VPN
configuration is a platform state check, not proof of traffic routing or tunnel
health. End-to-end routing must be verified with CheckVPN. Full independent
per-profile VPN orchestration is not implemented.

Additional limitations:

- Shell access may be blocked by the profile owner, OEM, or Android version. Anubis
  cannot remove such restrictions while preserving the specified ownership model.
- Managed/private profiles must be resumed and unlocked by their existing manager
  or Android settings. Anubis does not change profile availability.
- Hidden APIs need runtime verification across supported Android versions/OEMs.
  Android 10-15 and Xiaomi physical-device behavior have not been verified.
- Cross-profile icons/labels can be unavailable; no Personal app is launched as a
  metadata or launch fallback.
- Launcher pinning UI, reboot recovery and unrestricted Work freeze/launch remain
  unverified. Successful safe rejection is not a successful Work mutation test.

## Build and test

Use JDK 17 or 21, SDK 34 and the repository Gradle wrapper:

```
gradlew.bat assembleDebug testDebugUnitTest assembleDebugAndroidTest
gradlew.bat lintDebug
```

The debug package is `sgnv.anubis.app.workprofile`, signed with the local debug key.
It installs beside the release and can be updated with `adb install -r` without
clearing its configuration. It cannot replace a release signed with another key.
Release/nightly application IDs and signing configuration remain unchanged.

Development emulator integration (never run mutation against a primary phone):

```
adb -s emulator-5554 install -r app/build/outputs/apk/debug/anubis-0.1.6-beta.1-debug.apk
adb -s emulator-5554 install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s emulator-5554 shell am instrument -w -e mutate true sgnv.anubis.app.workprofile.test/sgnv.anubis.app.ProfileIntegration
```

Authorize the isolated app in Shizuku through its normal permission request.
The suite mutates only CheckVPN and temporary CheckVPN group assignments, restoring
its changes afterward. It preserves applications already disabled before the test.
A DUMP-protected debug-only `ProfileProbeActivity` runs the same suite without
instrumentation. Neither the activity nor suite is included in release/nightly.

## Verification recorded on 2026-11-28

- Untouched upstream snapshot: debug build passed.
- Feature: debug APK, test APK and five JVM identity/policy tests passed.
- Emulator API 36: real Room v3 migration and schema validation passed, including
  independent same-package policies, serial matching and targeted deletion.
- Personal (0/0) and Work (10/10): actual profile discovery and package enumeration
  passed; 258 and 224 installed packages respectively in the final run.
- CheckVPN copies: stale serials rejected for both; externally disabled Personal
  copy preserved. Owner-restricted Work freeze, launch, orchestration and actual
  ShortcutActivity dispatch rejected without changing either copy.
- An earlier accessible Personal CheckVPN run passed targeted freeze, exact-state
  restore and Binder launch. Later runs preserved its externally disabled state.
- Debug APK updates with `install -r` succeeded repeatedly. The installed release
  was preserved after a signature-mismatch update rejection.
- Work mutation success, Work startup VPN routing, VPN restoration, multi-profile
  mutation batches, reboot and Shizuku restart/reconnect are not verified.
- No physical phone was accessed or tested. No profile was created, removed or reset.

## Manual acceptance checklist

1. In Applications, switch profile and app-type filters; identical packages must
   remain distinct and system apps must initially be hidden.
2. Give two copies different groups; restart/update the test APK and verify both
   assignments persist independently.
3. On a profile whose owner permits shell access, freeze/restore CheckVPN and verify
   the other copy is unchanged. A pre-disabled app must remain disabled.
4. Open a managed Work app through Home and a pinned shortcut. Confirm its badge
   and startup CheckVPN logs identify the Work user. Unsupported profiles must show
   the exact restriction and must not open the Personal copy.
5. Test all four groups with v2rayNG. Verify the target profile's startup VPN and
   subsequent network changes in CheckVPN; do not infer routing from Personal VPN.
6. Pause/lock a profile using its existing manager; actions must fail without
   switching profiles. Resume/unlock and retry.
7. Stop/restart Shizuku and reboot the emulator. Re-authorize/start Shizuku normally;
   verify existing configuration and outstanding recovery entries survive.
8. Recover across accessible/unavailable profiles. Only journal-owned applications
   should be restored, and failures must remain retryable with visible errors.
9. Remove/recreate a disposable profile only in a separately authorized test setup;
   old serial-bound entries and shortcuts must reject the new profile.

## CheckVPN companion change

A separate source change in `D:/Git/CheckVPN` logs an immediate Activity startup
snapshot before Compose/ViewModel initialization and subsequent network capability
changes. Filter logcat by `CheckVPN.Startup`; messages include Android user ID,
default VPN flag, visible VPN count and monotonic time. It performs no network
requests and unregisters its callback on Activity destruction. Existing diagnostics
are preserved. Its APK builds, but startup/network-transition output in Work has
not been verified because shell launching is blocked there. CheckVPN is not a Git
checkout on this machine, so its sources are delivered separately from Anubis commits.

## Static verification and changed areas

Android lint passes with no errors (existing dependency/API/style warnings remain).
No lint checks were disabled. The added English locale covers the existing resource
file as well as profile and recovery additions; Russian defaults are preserved.

Changed source areas: profile/installed/managed models; Room database and DAO;
application repository and backup serializer; Shizuku manager/ProfileAccess;
orchestrator/VPN launch adapter; shortcut/uninstall handlers; Applications,
Home, add-picker, recovery, and VPN-client picker; English/Russian resources.
Tests and diagnostic entry points are confined to test/debug source sets.

Relevant platform contracts:
- [IActivityManager activity and force-stop APIs](https://android.googlesource.com/platform/frameworks/base/+/HEAD/core/java/android/app/IActivityManager.aidl)
- [IPackageManager user-scoped package APIs](https://android.googlesource.com/platform/frameworks/base.git/+/master/core/java/android/content/pm/IPackageManager.aidl)
- [Related upstream request #143](https://github.com/sogonov/anubis/issues/143)
