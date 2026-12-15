# LimitLock

Daily time limits for the Android apps that eat your day (Instagram, BGMI, YouTube...), with three levels of strictness, a Focus mode and quiet hours. Free, open source, no account, no ads, no tracking.

| Level | Name | What happens |
|---|---|---|
| 1 | Watch | Tracks time. One notification at the limit. |
| 2 | Remind | Notifications at 50%, 75%, 90% and 5 min left, then an on-screen reminder at the limit and every 15 min you keep going. Never closes the app. |
| 3 | Block | Notifications at 50%, 5 min and 1 min left. At the limit the app closes the moment it opens, until midnight. |

- **Screen time, every day, kept for good:** every app you used, for how long and how many times you opened it, unlocks, first use, an hour-by-hour chart and a 7-day chart. Go back to yesterday or any earlier day. Android itself keeps only about a week of detail; LimitLock saves each day on the phone and keeps it as long as the app is installed.
- **Focus mode:** 5 minutes to 4 hours (hard maximum). Every app closes the moment it opens, except calls, messages, clock and camera. Can't be stopped after the first minute.
- **Block screen you can always leave.** Back or Close takes you home. It shows a 5-minute "step away" timer as a suggestion, not a lock.
- **Block is locked for the day.** After a 10-minute undo window, a Level 3 limit can only get stricter; anything looser starts tomorrow.
- **Quiet hours:** every limited app stays closed in a nightly window, e.g. 11 PM to 6 AM.
- **Night summary** at 9:30 PM, a 7-day chart, average and streak for each app.
- **Updates:** checks GitHub once a day and offers a one-tap update.

## Install

1. Download the latest `LimitLock-x.y.z.apk` from [Releases](../../releases/latest) and open it on your phone (allow "Install unknown apps" for your browser or file manager).
2. The setup screen walks through Usage access, Accessibility, Notifications and Unrestricted battery.
   If the Accessibility switch is greyed out ("Restricted setting"): App info > ⋮ > **Allow restricted settings**, then try again. Android does this for every app installed from a file.
3. Xiaomi / Redmi / Oppo / Vivo / Realme / OnePlus: also turn on **Autostart** for LimitLock (setup shows this step on those phones).

New versions show up in the app (a notification plus a banner on the home screen). Tap **Update**, then **Install**. Your limits are kept.

## Privacy

- Your usage data and history never leave your phone (a small database inside the app). There are no analytics, ads, accounts or servers. Uninstalling LimitLock deletes the history.
- The Accessibility service only reads **which app is in front**. It never reads what is on screen or what you type ([Guard.kt](app/src/main/java/com/limitlock/engine/Guard.kt), [guard_service.xml](app/src/main/res/xml/guard_service.xml)).
- The only network request is the daily update check: a plain `GET` of this repo's latest release on `api.github.com`. It can be turned off in Settings ([Updater.kt](app/src/main/java/com/limitlock/update/Updater.kt)).

| Permission | Why |
|---|---|
| Usage access | Screen time per app, opens, unlocks, and saved daily history |
| Accessibility | Knowing the instant an app opens, and pressing Home to close it |
| Notifications | Reminders and the night summary |
| Ignore battery optimisation, foreground service, run at boot | So Android doesn't pause the timer |
| Internet, install packages | The update check and one-tap update |

## Honest limits

- Android doesn't let any normal app stop you from force-stopping or uninstalling LimitLock, or switching off its Accessibility service.
- Some phone makers kill background apps aggressively. Autostart and unrestricted battery fix most of it.

## Build

```
gradlew testDebugUnitTest      # unit tests + screenshot rendering into screenshots/
gradlew lintDebug
gradlew assembleRelease        # signed with your key if keystore/ exists, otherwise unsigned
```

Needs JDK 17+ and the Android SDK (platform 36). Point `local.properties` at the SDK (`sdk.dir=...`).

- How the code is organised and how to add a feature: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- Contributing: [CONTRIBUTING.md](CONTRIBUTING.md)
- Publishing a new version: [docs/RELEASING.md](docs/RELEASING.md)

## Licence

LimitLock is free software under the [GNU GPL v3](LICENSE): you may use, study, share and change it, and any version you share must stay open source under the same licence.

Font: [Onest](https://github.com/googlefonts/onest), SIL Open Font License 1.1 ([docs/OFL-Onest.txt](docs/OFL-Onest.txt)).
