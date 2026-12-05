# STEVORA Android — Wiki

**Current role:** native Android client for STEVORA OS; latest changes are under review, not released.

## Contents

- [Architecture & discovery](Architecture.md)
- [Build & release](Build-and-Release.md)
- [Security & troubleshooting](Security-and-Troubleshooting.md)
- [Repository README](../../README.md)

## Code paths / branches

`app/`, `common/`, `build-logic/`, Gradle wrapper and Android-specific modules are inherited from Home Assistant Companion. STEVORA product work and custom sources are branch-specific. Check each PR base; `main` is not proof of product branding.

**Product branch:** `feature/stevora-companion` (see STEVORA_PRODUCT_RELEASE_GATE.md in product worktree). **Next generation:** [PR #8](https://github.com/stefan1318/Ha_android/pull/8) on `main`, [Premium UI 2.0 #9](https://github.com/stefan1318/Ha_android/pull/9) stacked on #8.

## Functional boundary

OS is intended to define the shared authenticated model. Android handles local platform permissions, UI, notifications and microphone/audio only when actually available. Embedded Hey Stevora is an integration target, not a claim of released wake-word functionality.

## Documentation standards

Every update reports target branch, commit SHA, exact APK package/version/signer, build task, tests, installation/upgrade outcome and rollback. Release review follows [STEVORA_AGENTS.md](../../STEVORA_AGENTS.md) and upstream AI_POLICY.
