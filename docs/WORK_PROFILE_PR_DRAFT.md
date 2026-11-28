# Suggested PR title

Support whole-profile No-VPN orchestration and profile-aware app launching

# Suggested description

Adds serial-aware multi-profile app identities, migration, lists and shortcuts,
plus an explicit whole-profile No-VPN mode. Anubis pauses opted-in Work profiles
through Shizuku before starting its VPN, confirms they have stopped, and restores
only its journal-owned pauses after VPN disconnection. Conflicting per-app groups
are rejected. Standard LauncherApps opens the correct profile instance without
shell cross-user launch restrictions.

Recovery preserves external disables/pauses. Work VPN state is checked separately
using strict parsing of the supported per-user diagnostic summary; unsupported
formats fail closed. Shelter ownership, existing profile data and accounts remain
in place. Selective Shelter hiding/unhiding is not part of this change.

Validation: debug/test APK builds, JVM identity/policy/parser tests, and Android 16
emulator integration for migration, enumeration, policy conflicts, persistent pause
ownership, local/shortcut Work launches, real v2rayNG activation/disconnection and
preservation of user-paused profiles. Physical-device, older Android/OEM, reboot,
credential and end-to-end routing checks remain outstanding.

AI-assisted development disclosure: implementation and tests were prepared with
OpenAI Codex. Human review and further device testing are required before merge.
