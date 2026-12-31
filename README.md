# Shelf: a simple phone audiobook player

Remembers your position, checks off finished chapters, and has a chapter timer
("play N chapters, then pause"). Chapters are read from the .m4b file itself.

## 1. Put the app online (once)
A phone can only install a web app from an https address. The easiest free option is GitHub Pages:

1. On github.com, create a new **public** repository (for example `shelf`).
2. Click **Add file > Upload files** and drop in everything in this folder
   (`index.html`, `sw.js`, `manifest.webmanifest`, `icon.svg`, `icon-192.png`, `icon-512.png`). Commit.
3. Go to **Settings > Pages**, set Source to *Deploy from a branch*, branch `main`, folder `/ (root)`, Save.
4. After a minute the app is at `https://<your-username>.github.io/shelf/`.

Only the app goes online. Your audiobook never leaves your phone.

## 2. Install it on the phone
- **iPhone (Safari):** open the address, tap Share, then **Add to Home Screen**.
- **Android (Chrome):** open the address, tap the ⋮ menu, then **Install app** (or Add to Home screen).

## 3. Get the book onto the phone
- **iPhone:** in the OneDrive app, open the .m4b, tap ⋯ > **Save to Files** (or make it available offline),
  then in Shelf tap **+ Add book** and pick it from Files.
- **Android:** download the .m4b from the OneDrive app (or copy it over USB) into Downloads,
  then in Shelf tap **+ Add book** and pick it.

The book is copied into the app, so you can delete the downloaded copy afterwards to save space.
Copying a 1 GB book takes a minute or two; keep the screen open while it runs.

## Using it
- Tap a chapter name to jump there. Tap the circle to check/uncheck it. Chapters check themselves off when you play past their end.
- Chapter timer: pick a number, tap Start. It pauses right at the start of the next chapter after that many chapter ends.
- Lock-screen / headphone controls work for play, pause, ±30 s and next/previous chapter.

## Android app
A real Android app with the same features is in [`android/`](android/README.md). It keeps your place on a watch or headset even after the app was closed.
