# STEVORA Android 2.2.0 — Unified Next-Generation Release Plan
Status: development authorized, not built or signed. Companion to OS master plan at https://github.com/stefan1318/stevora-home-assistant-apps/blob/planning/unified-nextgen-release-20261130/docs/roadmap/STEVORA-UNIFIED-NEXTGEN-1.2.0-2.2.0-2.6.0.md

## Contract-first execution (one coordinated cycle)
- Use only a connected STEVORA OS 1.2.0, Home Hub 2.9, Manifest 2.0, Adaptive Experience 2.0; NO Lite/HA generic mode.
- Compose-native dynamic navigation, room/device sections, role-gated settings, safe capability-driven controls, dynamic detail sheets and advanced secondary controls including backlights grouped under verified physical devices.
- Native Climate Center for one AC, three independent AC, heat-pump >=3 zones/system card, sensor-only read-only; Energy dashboards for meter/PV/inverter/battery/EV; robots and any future capability families via template registry.
- UI/UX 3.0: adaptive typography/materials, live icons/tiles/motion, pending/ack/confirmed/error states, TalkBack, reduced motion, 320px screens/tablets, BG/EN.
- Token/session security, reconnection, stale state, cross-home isolation, Admin/User/Panels; no hardcoded entities or room names.
- Test against canonical OS contract fixtures, network failures, unsupported types, read-only, empty sections, 2 homes.
## Release gates
1. Run existing CI and inspect current keystore/signing configuration without disclosing secrets.
2. Produce reproducible debug test APK and FULL release bundle/APK; **sign with original authorized signing key only**.
3. Verify signing certificate fingerprint against previously approved identity; NEVER create replacement key as a shortcut.
4. Firebase App Distribution upload requires valid project/app ID + credentials + signed artifact. Report exact release ID/tester distribution receipt and SHA-256 if successful; otherwise block honestly and retain build artifacts.
5. No auto-merge to main or deploy to physical clients without owner approval.
Related: OS issue #44 and energy #41.