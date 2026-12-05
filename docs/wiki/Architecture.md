# Android architecture & compatibility

**Design:** STEVORA OS → authenticated, versioned user/home-scoped capability manifest → Android native views and actions. HA direct OAuth/WebSocket path may persist as a **migration adapter**, not a second authority for identity, room mapping or permissions.

## Required invariants

1. Reuse server-authenticated roles; enforce authorization on the OS backend and show only allowed devices/actions.
2. Discover rooms/areas, physical devices, entities and capability categories without hardcoded home-specific IDs.
3. Preserve selected server, package ID `com.stevora.companion`, signing identity, monotonically increasing `versionCode` and user preferences in upgrades.
4. BG/EN; respect user-defined labels; indicate offline/unavailable rather than fabricated state.
5. For backlights use the **current OS contract**: verified parent-device capability, not independent dashboard tile. Ambiguous parent associations require diagnostics, not guessing. The 2026-12-03/04 OS policy supersedes older blanket bans in historical Android docs.
6. Voice/AI require live provider availability, Android runtime permissions, role grants and explicit consent. No automatic background recording claims.
7. Test against a fresh independent home and a second separate instance, admin and non-admin accounts, and negative/unavailable cases.

Sources: [OS policy in active dev](https://github.com/stefan1318/stevora-home-assistant-apps/blob/codex/unified-premium-ui-2/STEVORA_ECOSYSTEM_POLICY.md) · [Native Android PR](https://github.com/stefan1318/Ha_android/pull/8).
