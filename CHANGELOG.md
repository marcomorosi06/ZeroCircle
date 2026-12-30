# Changelog

## Unreleased

### Icon

- Replaced the template launcher icon with an original adaptive vector icon,
  including a monochrome layer for themed icons. No third-party assets used.
- Removed the unused bitmap launcher icons. The minimum version is Android 13.

### Privacy

- Disabled cloud backup and device-to-device transfer of app data.
- Network permissions are stripped from the merged manifest, even when a
  library declares them.
- Removed the encrypted dependency metadata block from the APK and the bundle.

### Build

- Updated the Compose BOM to 2026.12.00 (Material 3 1.5.0, Compose 1.13).
- Compile against Android 37.1, which Compose 1.13 requires. The target and
  minimum versions are unchanged.

### Theme

- Adopted the Material 3 Expressive theme and motion scheme.
- Added lilac light and dark palettes as the fallback for dynamic colors.

### Assistant

- ZeroCircle can be selected as the default digital assistant.
- Added the overlay: draw a circle or tap to select on-screen text, then copy it.
- Screen content is kept in memory only while the overlay is open. Password
  fields are skipped.

### App screens

- Added the first run: privacy promise, assistant choice and a real test.
- Added the home page with live setup status, features and privacy facts.
- Added settings for colors and motion, and the open source licenses page.

### Assistant setup and overlay

- The first run lists the three steps to follow in the system settings.
- Unsupported devices and work profiles are recognized and explained.
- The speech recognizer that Android requires can never become the default one.
- Overlay: selected text is highlighted, and it can be shared or fully selected.
- Overlay: controls move away from the selection, and back clears it first.

### Drawing

- The stroke is a smooth bright line with a colored halo that flashes on closing.
- A light follows the finger. Its colors come from the wallpaper, or from the
  lilac palette when dynamic colors are off. Calmer motion keeps it still.
- Touching the result panel no longer selects the text behind it.

### Image selection

- The circle becomes a rectangle that can be resized and moved.
- The selected area can be saved as a PNG next to the other screenshots. This
  needs no permission, and nothing is written unless Save is pressed.

### Haptics

- Every gesture and action has its own feedback: drawing, closing the loop,
  resizing, reaching a limit, buttons, switches, success and failure.
- It uses the effects of the system and follows the touch feedback setting of the
  phone.

### Text recognition

- Text in images is read on the phone, with models included in the app.
- Reading happens in an isolated process, without permissions, network or
  files. The process ends when the overlay closes.
- Tap a word to select it and tap it again for the whole line. Two handles
  extend the selection. Selecting text removes the rectangle.
- Added ONNX Runtime 1.28.0 and the PaddleOCR models, with their licenses.

### Diagnostics

- When text recognition fails, the overlay says so and shows a short code.
  The log has the technical error and never contains text from the screen.

### Emulator

- Debug builds include the x86_64 OCR library, so text recognition can be
  tested in the emulator. Release builds still contain only arm64.

### Text recognition fixes

- Images are now prepared by the native engine. Doing it in Kotlin could take
  far too long in debug builds, until the reading was abandoned.
- Worked around a defect of Android 13 in the exchange with the isolated process.
- Added "Test text recognition" in the settings, with a report to copy. It uses
  a sample image and never the content of the screen.

### Text recognition fallback

- When the isolated process fails, the text is read in a second process of the
  app. It is less restricted, but still has no network and ends with the overlay.
  The isolated process is always tried first, unless it already stopped answering.
- The overlay now says when no text was found in the image.
- The test in the settings checks both processes and reports why they ended.

### Text recognition details

- When no text is found, "Copy details" copies a few numbers about the image and
  the reading. They never contain text or pictures from the screen.

### Android 17

- Fixed the overlay on Android 17, where text could not be selected and images
  could not be saved. Apps that target it must declare that they use the
  screenshot and the text of the screen, or they silently receive nothing.
- Added the READ_ASSIST_STRUCTURE_SCREEN_CONTENT permission, needed for the text.
- The overlay says when Android gave no screenshot, instead of finding no text.

### Isolated process only

- Removed the fallback process for text recognition. It was not the solution, and
  the screen is now read only in the isolated process, without files or network.

### License

- ZeroCircle is now licensed under the EUPL 1.2. The full text is in LICENSE and
  in the licenses page of the app, before the third-party licenses.

### Translation languages

- Added "Translation languages" in the settings. The browser downloads an Opus-MT
  model, then the app imports its four files, checks it and lets the user try it.
- Imported models are opened only in a new isolated process, without permissions,
  network or access to other files.
- The tokenizer, the language rules and the decoder come from FFmpeg GUI, by the
  same author and under the same license.

### One file for each language

- A language is now one download with both directions, instead of eight files. Its
  notification opens ZeroCircle, which checks the hash and imports it.
- Added the script and the GitHub workflow that build and publish these files. The
  hashes in `translation_packs.json` are part of the app.
- The `.gitignore` now lists what may be uploaded, and excludes everything else.

- The languages page says what each file translates, and which ones are ready.

### Translation on the screen

- "Translate" puts the translation over the original texts, with their position,
  size and colors. Each one appears as soon as it is ready.
- The language of the screen is recognized. The two languages can be changed in
  the overlay, and the last one chosen to read is remembered.
- Translated texts can be selected, copied, shared and saved in the image.

### Faster translation

- The translate icon is always in the overlay, also while the text is being read.
- Each word takes about a quarter of the time: the vocabulary of the model was
  unpacked again for every one of them.
- The parts of a model load together, and they start before the button is touched
  when the screen is in another language.
- The vocabulary of a model is read several times faster.

### Less memory and battery

- The text recognition ends as soon as the screen is read, before a translation.
- The model is not loaded early with the battery saver, or on phones with little
  memory. It is freed after a minute without translations.

### Text selection

- Text can be selected while the screen is still being read: the lines appear at once,
  and the one under the finger is read before the others.
- Hold a text to select a word and move to add more. The ends of the selection grow by
  words and go back letter by letter, with a magnifier, as in every Android text field.
- Highlight a text with a straight stroke, or circle it. A circle around something else
  is still an image, and one button turns one kind of selection into the other.
- Another tap on the selection takes the line, then the whole text around it.
- The place of each letter comes from the empty columns between the words and from the
  usual width of the letters. Columns and cards side by side no longer mix.
- What is read in the image is corrected with the text given by the app. This also
  makes the alphabets that the models cannot read selectable and translatable.

### Scroll and translate

- The translation can stay on while the app is used. The touches go to the app, the
  texts move with the page, and only the new ones are translated.
- It uses only what an assistant already has: no accessibility service, no screen
  recording and no new permission. Android shows its usual flash on the border of the
  screen each time that a picture is taken, so they are as few as possible.
- It stops with its button or with the lock screen. It never reads its own texts, a
  video on the page does not restart it, and apps that hide their screen are left alone.
- The text recognition starts again only for a new page, and ends after a minute in
  which nothing is read.
- A selected text can be translated alone, in its own panel.
- Sentences already translated are remembered until the overlay closes, in memory only.
- Fixed: changing the languages during a translation unloaded the models each time.

### Screens that cannot be seen

- The overlay no longer covers a protected app with a black image. It says that the app
  hides its screen, that the access is turned off, or that Android gave nothing, and
  opens the right settings when there is something to do.
- Without an image, the text given by the app can still be selected and translated.

### Images

- The selected area can also be copied and shared, not only saved. The image is given
  from memory to the app chosen by the user, and forgotten after ten minutes.

### Look and speed

- The actions of a selection are next to it. Those of the whole screen are in a floating
  toolbar at the bottom.
- Moving a finger no longer composes the interface again, and the stroke is drawn with
  about half of the layers.
- New home page with the gestures and the real state of the translation, transitions
  between the pages, collapsing titles and icons from the Material Symbols.
- No white flash when the app starts with the dark theme.

### Dependencies

- No new library. ONNX Runtime stays at 1.28.0: since 1.29 it contains a telemetry
  client for Android, which the manifest now keeps out of the app in any case.
- Tests check the permissions, the image provider and the telemetry of the libraries.

### Softer haptics

- Drawing, resizing or moving the selected area and dragging the bar of the live
  translation are one soft and continuous vibration instead of a burst of ticks. It
  fades when the finger stops and follows the touch feedback setting of the phone.
- Added the VIBRATE permission, because the system effects are only single ticks. Android
  grants it without asking, and it gives access to no data.
- Phones that cannot control the strength of the vibration use ticks, rarer than before
  while resizing.
- Selecting text in a hurry no longer buzzes at every letter.
- New effects: the start and the end of the lists, the limits of the live translation bar,
  its errors, and dismissing a dialog.

### Fixes

- The bar of the live translation was more than twice as tall as it should be.
