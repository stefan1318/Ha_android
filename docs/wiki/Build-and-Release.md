# Android build, CI and release gate

## Local development

Use Android Studio and the checked-in Gradle wrapper in the chosen source branch. Start with:

```bash
git clone https://github.com/stefan1318/Ha_android.git
cd Ha_android
./gradlew tasks --all
```

Select the appropriate STEVORA variant/task **after inspecting the chosen product branch and workflow**; an upstream HA APK with a green build is not a STEVORA APK.

## Workflows

- [STEVORA debug](https://github.com/stefan1318/Ha_android/blob/main/.github/workflows/stevora-debug.yml)
- [STEVORA full release](https://github.com/stefan1318/Ha_android/blob/main/.github/workflows/stevora-full-release.yml)
- [All Actions](https://github.com/stefan1318/Ha_android/actions)

Check the workflow inputs, commit SHA, branch, build artifact/package identity and signing settings. The verified historical product branch is `feature/stevora-companion`. Next-Gen [PR #8](https://github.com/stefan1318/Ha_android/pull/8) and Premium UI [#9](https://github.com/stefan1318/Ha_android/pull/9) are **under review**.

## Before signing / Firebase or public release

Confirm application ID and icon; check original signing key and certificate fingerprint, increasing versionCode, secure OAuth/HTTPS, device controls and permissions, BG/EN, release notes, and **physical in-place upgrade** over existing signed app. Never generate an unrelated signing identity and claim seamless upgrades. Firebase Distribution requires configured credentials and confirmed upload; CI success alone is not delivery.

Treat missing original release keys, untested migrations or failed on-device tests as **blocking**. No production update without human approval and rollback plan.
