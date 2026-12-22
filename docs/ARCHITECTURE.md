# How LimitLock is built

One Android module (`app`), Kotlin + Jetpack Compose, no server. Code is grouped by feature under `app/src/main/java/com/limitlock/`:

| Package | What lives there |
|---|---|
| `core` | Small shared pieces: time and duration formatting (`Time.kt`), notifications (`Notes`), permission checks (`Perms`), once-a-day alert log |
| `limits` | A daily limit (`Rule`, with its optional pause and open limit), the three levels (`Levels`), saving and the "locked for today" rule (`RuleStore`), the once-a-day 5 extra minutes (`ExtraTime`), suggested apps |
| `settings` | App-wide settings such as quiet hours, the night summary and the weekly review (`Config`) |
| `web` | "Close websites too": which browsers are read, and which site belongs to which app (`Sites`). `Guard` reads the address bar and hands the site's app to `Enforcer` as if the app itself were open |
| `strict` | Strict mode (`Strict`): time-boxed, only extendable, capped at midnight. `Guard` closes guarded Settings screens that show LimitLock |
| `wallpaper` | The live wallpaper (`LimitWallpaper`, a `WallpaperService`) and its looks (`Scenes`): the built-in `DriftScene`, plus an `ImageScene` for every picture in `assets/wallpapers/`. Draws only while visible; switching the look in Settings changes it at once |
| `protect` | Staying alive and in place (`Protection`): restart after swipe-away (`WatchService.onTaskRemoved`) and a 15-minute `KeepAlive` alarm, hiding from recent apps, the "switched off" check and `ProtectionOffPolicy`, and the policy-free device admin (`Admin`) that blocks uninstalling |
| `review` | The weekly review (`WeekReview`): pure `compute` from seven days of `DayStats` plus tasks, and `build` that reads history |
| `usage` | Reading Android's usage records (`DayUsage`) into per-day stats (`DayStats`: time and opens per app, unlocks, first use, hourly) |
| `history` | Saved daily screen time (`HistoryDb`, SQLite) and copying each day out of Android before it forgets it (`UsageHistory`) |
| `focus` | Focus mode state (`Focus`) and the Quick Settings tile (`FocusTile`) |
| `schedule` | Day-and-time schedules (`Schedule`, `Schedules`), including windows that run past midnight |
| `widget` | Home screen widget (`LimitWidget`): plain RemoteViews layouts (`layout/widget_small`, `widget_wide`), refreshed by `Enforcer` once a minute while the screen is on. Only widget-safe views in those layouts (no plain `View`) |
| `tasks` | The Today list (`Tasks`, its own `tasks.db`): at most 5 open a day, unfinished tasks roll over, done tasks kept for history. Repeating tasks are a series (`Repeat` mask, `series` id); each day due gets a fresh copy from the newest one. Reminders (`Reminders`, `ReminderReceiver`) keep one alarm set for the next one due |
| `backup` | Export everything to one JSON file and restore it without loosening locked limits (`Backup`) |
| `engine` | Everything that runs in the background: the Accessibility service (`Guard`), the decision loop (`Enforcer`), the foreground service (`WatchService`) and its lock screen card (`LockCard`, buttons in `TaskActions`), the block screen (`BlockActivity`), reboot handling |
| `engine/policy` | The rules that decide what happens to the app on screen (see below) |
| `update` | Daily GitHub release check (`Updater`) and download + install (`UpdateInstaller`) |
| `ui` | Compose screens and components. Screens take plain data and callbacks, so they render in tests without a phone |
| `MainActivity.kt` | Holds the screen state and connects the UI to the packages above |

## How a block happens

```
Android ──"Instagram came to the front"──▶ Guard (Accessibility)
                                             │
                                             ▼
                                         Enforcer ── counts time live, once a second
                                             │
                     asks each Policy in order, first answer wins
                                             │
 ProtectionOff ─▶ Focus ─▶ QuietHours ─▶ Schedule ─▶ TaskLock ─▶ Pause ─▶ OpenLimit ─▶ DailyLimit   (each ...Policy)
                                             │
                               Actions: block / notifyOnce
                                             │
                        Home key + BlockActivity (always closable)
```

`PausePolicy` and `OpenLimitPolicy` act but return nothing (unless the open limit closes the app), so the daily limit is still checked after them.

A website counts as its app: when a browser shows instagram.com and Instagram has a limit, an active schedule or a task lock, `Enforcer` treats Instagram as the app on screen (`Moment.web` is true). Closing it uses Back instead of Home, so only the page goes.

Android only sends "page changed" events while websites or strict mode need them (`Guard.syncEvents`); otherwise the service sees app switches only.

Without the Accessibility service, `Enforcer` falls back to polling `DayUsage`. That works, but some phones write usage records minutes late.

## Adding a feature

Most new features are one of these three kinds.

**1. A new reason to close or nag an app** (school hours, app groups, a weekly budget...)

1. Write a class that implements `Policy` in `engine/policy/`. Its `check(moment, actions)` gets the app on screen, the time and its usage. Return `null` to pass, or a short status line if your policy handled it.
2. Add it to `Policies.all`, in the right order.
3. If it needs its own block screen text, add a mode constant and a case in `BlockActivity`.
4. Add a test like the ones in `UpdateAndPolicyTest`, using `FakeActions`.

The engine itself doesn't change.

**2. A new setting**

Add a getter and setter to `settings/Config.kt`, a field to `SettingsState`, and a row in `SettingsScreen`. Keep values in `SharedPreferences` with a default, so older installs keep working.

**3. A new screen**

Write a `@Composable` that takes plain data and callbacks (no `Context`), add it to the `Screen` enum in `MainActivity`, and add a screenshot test in `ScreensTest`.

## Conventions

- Settings and limits live in `SharedPreferences` as small JSON; daily history lives in SQLite (`history.db`). To change the database, raise `HistoryDb.VERSION` and add the step in `onUpgrade`, never drop saved days.
- When a stored format changes, read the old format too: people update over old versions.
- All times are epoch milliseconds. A "day" runs from local midnight to midnight (`Day.start`).
- User-facing text is short, plain and specific.
- Every behaviour change comes with a test. `gradlew testDebugUnitTest lintDebug` must pass.
