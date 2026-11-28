# Suggested PR title

Add profile-aware application identities and management safeguards

# Suggested description

Applications installed in different Android users/profiles currently share a
package-only configuration and are operated on as the Anubis process user. This
change discovers existing profiles through Shizuku Binder APIs and carries package,
user ID and persistent serial through configuration, lists, group batches, recovery
and shortcuts. Room migration preserves legacy assignments in their original user.

Adds profile and app-type filtering, standard user icon badging, ownership-based
freeze recovery, stale-profile rejection, and explicit handling of owner-enforced
shell restrictions. Existing VPN controls stay scoped to the Anubis profile;
foreign-profile launches require separate target-profile VPN verification.

Validation: untouched upstream and feature debug builds; five JVM tests; API 36
emulator tests for Room migration, independent policies, enumeration in Personal
and Shelter Work, externally disabled state preservation, and safe rejection of
Work operations/shortcuts under `no_debugging_features`.

Not ready for submission: successful unrestricted Work freeze/launch and routing,
OEM/version compatibility, reboot/reconnect, launcher pinning and full per-profile
VPN orchestration remain unverified or unsupported. See WORK_PROFILE_SUPPORT.md.
No profile policy, owner, data or authenticated session is reset or migrated.

AI-assisted development disclosure: implementation and tests were prepared with
OpenAI Codex; maintainer/user review and device testing are required before merge.
