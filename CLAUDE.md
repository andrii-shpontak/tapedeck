# Tapedeck — working notes for Claude

## UI changes start in the preview

`docs/preview/index.html` is a clickable, offline HTML replica of every screen and state of the app
(Material 3, light/dark, real Ukrainian strings). It is the design source of truth.

For any visual or UX change, in this order:

1. Change `docs/preview/index.html` first.
2. Show it to the owner (open it in the browser) and wait for an explicit OK.
3. Only then change the Compose code, and keep both in sync: the preview must keep matching
   what the app renders. A UI change that is not reflected in the preview is unfinished.

Do not build or run the app to explore a design — that is what the preview is for.

## Project facts

- Kotlin + Jetpack Compose (Material 3), Room, WorkManager, Storage Access Framework.
- yt-dlp and FFmpeg run on the device through `io.github.junkfood02.youtubedl-android`
  (GPL-3.0, which is why this project is GPL-3.0).
- UI strings live in `app/src/main/res/values/strings.xml` (Ukrainian).
- Pure logic (naming, yt-dlp arguments, probe parsing, rename planning) has no Android imports and
  is covered by JVM unit tests in `app/src/test`.
