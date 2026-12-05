# Android security, diagnostics & support

Do not commit Firebase credentials, signing keystores, API tokens, personal home URLs or user/device data. Validate TLS; store credentials only with approved secure storage. Do not equate visible admin navigation with permission—verify each command server-side. On disconnect, show offline/read-only state and block actions.

| Issue | Diagnostic path |
| --- | --- |
| App shows upstream HA branding | Check selected branch/variant, launcher assets, applicationId and STEVORA build gate. |
| Rooms/devices missing | Inspect authenticated server, manifest revision, visibility, HA registry, disabled/unavailable entities and manual mappings. |
| Backlight appears as a separate tile | Compare selected OS contract and physical parent association; check latest Dec 3/4 policy and implementation. |
| App cannot update in place | Confirm same applicationId **and signing certificate**, versionCode and no unapproved data reset. |
| Voice unavailable | Confirm real OS provider, platform audio permission and supported voice mode; do not fabricate active status. |
| Firebase upload absent | Confirm credentials, completed Distribution job and returned distribution evidence. |

For a bug report attach commit/branch, OS version, redacted logs, actual build artifact and tested device. Keep home and auth identifiers out of public issues.
