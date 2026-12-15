# Contributing

Bug reports, ideas and pull requests are welcome.

## Reporting a bug

Open an issue with:

- the phone model and Android version
- the LimitLock version (Settings, bottom of the page)
- what you did, what you expected, and what happened instead

Many problems come from phone makers stopping background apps. Please check that Autostart and unrestricted battery are on before reporting.

## Making a change

1. Read [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md). New blocking or reminding behaviour is usually a new `Policy`.
2. Keep pull requests to one change each.
3. Add or update tests, then run:
   ```
   gradlew testDebugUnitTest lintDebug
   ```
   Screenshot tests write PNGs to `screenshots/`. Include before and after images for UI changes.
4. Don't add analytics, ads, trackers or network calls. The only network use is the update check.

By contributing you agree that your work is released under the GPL-3.0 licence of this project.
