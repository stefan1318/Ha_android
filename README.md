# STEVORA Android — native client development

> **STEVORA fork/workstream, documentation snapshot 2026-12-06.** This repository descends from the Home Assistant Android Companion project. The upstream Play Store links below are **not STEVORA downloads**.

**Role:** Native Android client for the future STEVORA OS API. The OS is the source of truth for homes, rooms, devices, permissions, categories and available assistants. Existing HA OAuth/WebSocket behavior can be used as a temporary compatibility adapter; full native OS API migration and product acceptance are not implied by this README.

## Branches & actual release state

- `main` carries upstream Companion sources and existing STEVORA tooling; **do not infer the contents of a product APK from a `main` build alone**.
- `feature/stevora-companion` is identified in the product gate as the existing STEVORA product line, with package ID `com.stevora.companion`; do not change app identity or signing keys without an explicit migration plan.
- [Next-Gen Android PR #8](https://github.com/stefan1318/Ha_android/pull/8) and [Premium UI 2.0 PR #9](https://github.com/stefan1318/Ha_android/pull/9) are **open work in progress**, not production releases; #9 is stacked on #8. [Planning PR #7](https://github.com/stefan1318/Ha_android/pull/7) discusses the proposed Android 2.2.0 coordinated release.
- Signed Android/Firebase delivery requires the original signing identity and explicit release verification. Debug builds and passing CI **do not equal a signed update**.

## STEVORA documentation

[Wiki home](docs/wiki/Home.md) · [Architecture & discovery](docs/wiki/Architecture.md) · [Build, testing & releases](docs/wiki/Build-and-Release.md) · [Security & troubleshooting](docs/wiki/Security-and-Troubleshooting.md).

[STEVORA agent rules](STEVORA_AGENTS.md) · [Build workflows](.github/workflows/stevora-debug.yml) · [Full-release workflow](.github/workflows/stevora-full-release.yml) · [GitHub Actions](https://github.com/stefan1318/Ha_android/actions).

The `docs/wiki` pages are versioned, **wiki-ready source pages**, not edits to GitHub's separate native Wiki.

## Non-negotiable invariants

- Multiple independent homes; no fixed URL, entity IDs, rooms, user names or hidden permissions.
- Dynamic capability-driven cards, accurate offline and unavailable states, BG/EN and existing manual mappings.
- Under the **newer OS policy of 2026-12-03/04**, a detected backlight is a nested capability on its verified physical parent device, not a standalone home tile; historical blanket prohibitions are superseded in the active OS specification. Runtime parity is subject to testing.
- Native microphone/wake word and AI are available **only when implemented, authorized, configured and tested**.
- Protect app package/signature/versionCode and in-place upgrades; do not install production-changing test builds on the assumption of compatibility.

## Ecosystem

[STEVORA OS](https://github.com/stefan1318/stevora-home-assistant-apps) · [STEVORA iOS (private)](https://github.com/stefan1318/stevora-ios-private) · [Owner-only Memory & Sync](https://github.com/stefan1318/stevora-memory-sync).

**English:** This is the STEVORA Android development fork, not an official STEVORA Play Store release. Verify the selected branch, product ID, signed artifact and physical-device acceptance before distribution.

---

## Upstream Home Assistant README (reference only)

The upstream information below describes **Home Assistant Companion**, including its stores, badges and contribution process. It is not evidence that STEVORA is available through those channels.

# Home Assistant Companion for Android

[![Build Status](https://github.com/home-assistant/android/actions/workflows/onPush.yml/badge.svg)](https://github.com/home-assistant/android/actions/workflows/onPush.yml)
[![E2E Status](https://github.com/home-assistant/android/actions/workflows/e2e.yml/badge.svg)](https://github.com/home-assistant/android/actions/workflows/e2e.yml)
[![Play Store](https://img.shields.io/badge/Play%20Store-Download-blue?logo=google-play)](https://play.google.com/store/apps/details?id=io.homeassistant.companion.android)
[![Play Store Beta](https://img.shields.io/badge/Play%20Store%20Beta-Download-blue?logo=google-play)](https://play.google.com/apps/testing/io.homeassistant.companion.android)
[![Discord](https://img.shields.io/discord/330944238910963714?label=Discord&logo=discord)](https://discord.gg/c5DvZ4e)
[![Stars](https://img.shields.io/github/stars/home-assistant/android?style=social)](https://github.com/home-assistant/android/stargazers)

Welcome to the **Home Assistant Companion for Android**! This is the official Android app for [Home Assistant](https://www.home-assistant.io/), a powerful open-source home automation platform. Join us in building an app used by millions of users worldwide.

---

## Features

- **Control Your Smart Home**: Seamlessly interact with your Home Assistant instance.
- **Native Android Experience**: Leverage Android-specific features like widgets, notifications, and location tracking.
- **Customizable**: Tailor the app to your needs with themes, dashboards, and more.
- **Open Source**: Contribute to a project that empowers users to take control of their smart homes.

## Get the app

- **[Download from the Play Store](https://play.google.com/store/apps/details?id=io.homeassistant.companion.android)**
  Join the [Play Store Beta](https://play.google.com/apps/testing/io.homeassistant.companion.android) to test new features early.
- **Other Stores**: The app is also available in other app stores.

## Documentation

Looking for help? Check out the [Home Assistant Companion Documentation](https://companion.home-assistant.io/) for detailed guides on using the app.

## Report a bug or request a feature

Found a bug or have an idea for a new feature? Let us know!

- **[Open a Bug Report](https://github.com/home-assistant/android/issues/new?template=bug_report.yml)**
- **[Request a Feature](https://github.com/home-assistant/android/issues/new?template=feature_request.md)**

We appreciate your feedback and contributions to make the app even better!

## Contributing

We are thrilled to welcome contributions from the community! This app exists thanks to the incredible efforts of the Home Assistant community. Whether you're fixing bugs, adding new features, or improving documentation, your contributions make a difference.

Every contribution, big or small, is greatly appreciated. Together, we can make the Home Assistant Companion for Android even better!

### Getting started

1. Read the [Developer Guide](https://contributors.home-assistant.io/companion/android/).
2. Fork the repository and create a branch for your changes.
3. Submit a pull request and join the discussion!

## Join the community

Connect with other contributors and users in our vibrant **[Discord Community](https://discord.gg/c5DvZ4e)**: Join the **[#Android](https://discord.com/channels/330944238910963714/1346948551892009101)** channel to chat with developers and contributors.

## Star the repository

If you find this project useful, consider giving it a star on GitHub!
It helps others discover the project and motivates us to keep improving.

<a href="https://next.ossinsight.io/widgets/official/analyze-repo-stars-history?repo_id=179008173" target="_blank" style="display: block" align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://next.ossinsight.io/widgets/official/analyze-repo-stars-history/thumbnail.png?repo_id=179008173&image_size=auto&color_scheme=dark" width="721" height="auto">
    <img alt="Star History of home-assistant/android" src="https://next.ossinsight.io/widgets/official/analyze-repo-stars-history/thumbnail.png?repo_id=179008173&image_size=auto&color_scheme=light" width="721" height="auto">
  </picture>
</a>

[![Home Assistant - A project from the Open Home Foundation](https://www.openhomefoundation.org/badges/home-assistant.png)](https://www.openhomefoundation.org/)
