# Habitlock

A habit tracker for Android that can insist: reminders range from a notification to
blocking the phone until the habit is done, and a photo can be checked by Gemini
(your own API key) before a habit counts as complete.

- Categories and subcategories, each with its own icon and colour, and history for both
- Any mix of reminders: notification, alarm, repeating alarm, and a phone block that only
  lets essential apps through
- Completed by hand, by a photo, or by opening an app you link to the habit
- A test mode in which blocks appear on time but can be closed
- Home screen widgets: today's habits, and how much of a category gets done
- A fail time, after which an unfinished habit counts as failed
- Works offline and syncs when there is a connection. Only signing in needs one.

The clickable design prototype is in [`mockup/index.html`](mockup/index.html).

## Build

Only Docker is needed.

```bash
./build.sh                                      # app/build/outputs/apk/debug/app-debug.apk
./build.sh :core:test :app:testDebugUnitTest    # unit tests
./build.sh --stop                               # remove the warm build container
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Releases

Every change to the app that reaches `main` is tested, signed and published on the
[releases page](https://github.com/CantarinoG/habitlock/releases) as `habitlock.apk`. Install a newer
one over the old one to update.

Releases are signed with the key in the `HABITLOCK_KEYSTORE_BASE64` and `HABITLOCK_KEYSTORE_PASSWORD`
repository secrets. Android refuses to update between a release and a local debug build, because
their keys differ, so uninstall one before installing the other.

## Backend

Accounts and sync use [Supabase](https://supabase.com). For your own project:

1. Run the files in [`supabase/migrations`](supabase/migrations) in the SQL Editor, in order.
2. Under Authentication, Sign In / Providers, Email, turn off **Confirm email**.
3. Put the project URL and *publishable* key in `app/build.gradle.kts`. The publishable key is
   meant to be public; row level security keeps each account's data apart. Never use the secret key here.

`-PsupabaseUrl=` and `-PgeminiUrl=` point a build at other servers, for testing.

## On the phone

Settings lists every permission the app needs and whether it is allowed. Xiaomi phones need a few
extra steps, such as Autostart, which are listed there too.

Photo checks need a Gemini API key from [AI Studio](https://aistudio.google.com). The key is
encrypted on the phone. The key and photos are never synced; photos go only to Gemini.

The block steps aside for phone calls and the camera. If it ever gets stuck, remove the app from a
computer with `adb uninstall com.habitlock.app`.

## Layout

| Path | What |
| --- | --- |
| `core` | Plain Kotlin: schedule, stats, sync rules, Supabase and Gemini clients |
| `app` | Android: screens, storage, reminders, block, camera |
| `supabase` | Database tables and rules |
