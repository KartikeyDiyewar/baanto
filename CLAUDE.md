# Project guide

Android app **Baanto** that tracks monthly expenses from bank SMS read on the phone and splits shared payments.
The application id is `com.baanto.app`. The Kotlin package stays `com.expenses.app`. The backend is Supabase
(`docs/supabase-setup.md`). Read `docs/product.md` first: it holds decisions the design does not show.

## Build and run

```bash
./gradlew :parser:test            # SMS parser unit tests (JVM)
./gradlew :app:assembleDebug      # build the app
./gradlew :splits:test            # split and balance maths (JVM)
./gradlew :splitwise:test         # Splitwise export reader (JVM)
./gradlew :app:testDebugUnitTest  # app unit tests
```

Never commit `server/.dev.vars`, service-account JSON files, `google-services.json` or any other secret. The
Supabase URL and publishable key may be committed. Never put a `service_role` or secret key in the app or repo.

Debug builds have the app id `com.baanto.app.debug` (version name ends in `-debug`), so they install next to the
released app `com.baanto.app` and never replace it.

## Layout

- `app/` Android app, Kotlin and Jetpack Compose, package `com.expenses.app`.
- `parser/` pure Kotlin module that turns SMS text into payments. No Android dependencies.
- `splits/` pure Kotlin module for split rounding and balances. Test vectors: `shared/vectors/`.
- `splitwise/` pure Kotlin module that reads a Splitwise export (CSV).
- `supabase/` Postgres schema, RLS and RPCs for the live project `xkhwlmkabjqmlsmpejhp`.
- `web/` Baanto-branded static friends' pay page.
- `design/spec/` exported copy of the Figma design.
- `docs/product.md` product decisions and version 1 scope.

## Rules

- The design is the source of truth. Match `design/spec` exactly: spacing, radius, colours by token name, text styles.
- Use theme tokens, never raw colour values, in screens and components.
- Text is never smaller than 14sp. Touch targets are at least 48dp. State is never shown by colour alone.
- Never use emoji as icons. Rows, tiles and empty states use the 3D icons; the bottom bar and top bar use the line icons.
- SMS content never leaves the phone and is never written to logs.
- The app name appears only in `strings.xml` (`app_name`). Link host comes from `BuildConfig.LINK_HOST`.
- Plus is not in version 1: do not build or show it.
- Versions live in `gradle/libs.versions.toml`. AGP 9 has Kotlin built in: do not apply `org.jetbrains.kotlin.android`.
