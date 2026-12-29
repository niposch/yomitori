# Looking up another app's text

An app that shows text of its own in a language someone learns, such as a video player with subtitles, can hand Yomitori a text with one character tapped in it. Yomitori opens its overlay over that app, with the word looked up, as if it had read the text from the screen itself. A card made from it can have the video's frame, the line said aloud and a link to the moment.

It's made for Kikitori, a video player for learning a language, but any app may send it. The names on this page are in the source as `Protocol.kt`. This is version 1; [Versions](#versions) says how the two apps find out whether they fit.

## The intent

Start an activity, from an activity of yours, with:

| | |
|---|---|
| Action | `de.niposch.yomitori.action.LOOK_UP` |
| Type | `text/plain` |
| Flags | `FLAG_GRANT_READ_URI_PERMISSION` if there are files. `FLAG_ACTIVITY_NO_USER_ACTION` keeps a video app from going into picture-in-picture, `FLAG_ACTIVITY_NO_ANIMATION` looks calmer |

Find the app by the action (`queryIntentActivities`, with the action under `<queries>` in your manifest), look at its [versions](#versions), and set the component you found. Yomitori's application ID is `de.niposch.yomitori`, and the debug build's `de.niposch.yomitori.debug`; take no other app for it.

| Extra | Type | |
|---|---|---|
| `Intent.EXTRA_TEXT` | String | The text. The only one that must be there; at most 2,000 characters are used. With only `…extra.LANGUAGE` instead (several languages with commas between them), Yomitori offers to set up those that aren't, or opens if they are |
| `…extra.OFFSET` | int | The character tapped (a UTF-16 index), 0 if left out. The word it's in is looked up |
| `…extra.TEXT_BOUNDS` | int[4] | Where the text is on the screen: left, top, right, bottom, in pixels |
| `…extra.CHARACTER_BOUNDS` | int[4 × length] | The same for each character, for the highlight on the word. Zeros for one with no room, such as a line break. Ignored if the length doesn't match |
| `…extra.TITLE` | String | The video's title |
| `…extra.URL` | String | A link to the moment, http or https |
| `…extra.PLAYBACK_TIME` | String | The time in the video as people read it, `12:34` |
| `…extra.HIDE_STATUS_BAR` | boolean | Your activity has hidden the status bar, and it stays hidden under the overlay. It comes back otherwise |
| `…extra.PICTURE` | Uri | The video's frame, without the subtitles: any picture Android can decode, up to 10 MB |
| `…extra.AUDIO` | Uri | The text said aloud: `audio/mp4`, `audio/mpeg`, `audio/ogg` or `audio/wav`, up to 10 MB |
| `…extra.VERSION` | int | The version of this page the intent is written in, 1 if left out. The other extras are read as that version has them |
| `…extra.LANGUAGE` | String | The text's language as a tag, `ja` or `pt-BR`. Yomitori uses the settings profile for it: its dictionaries, voice and Anki deck. If there's none yet it offers to set the language up, and if it doesn't know the language it says so. Left out, it's the profile for your app |
| `…extra.SPEAKS` | String | The user's main language as a tag, `de`, if your app has asked for it. A language Yomitori then sets up has its words explained in it, without asking again. Left out, it's the phone's language |
| `…extra.MORE_BOUNDS` | int[4 × n] | Where you show more text that can be tapped, such as the other lines of a transcript: a rectangle each, in pixels on the screen, at most 100 |
| `…extra.ON_MORE` | PendingIntent | Told of a tap on one of those (below) |

`…extra.` is `de.niposch.yomitori.extra.`. Anything missing or senseless is left out, and the lookup goes on without it.

## Taps on your other text

The overlay lies over your activity and takes its touches; a tap beside the text closes it. With `MORE_BOUNDS` and `ON_MORE`, a tap inside one of those rectangles is handed to you instead: Yomitori sends the PendingIntent with the ints `…extra.X` and `…extra.Y`, the place on the screen. Find the text there and send a new intent with it, as for the first tap. It takes the place of the one before in the open overlay, with a picture and sound of its own. The PendingIntent has to be mutable, or the place gets lost. Leave out the text you sent itself: taps on its words need no asking.

## Versions

The version is one number. It goes up only when an app written for the one before would go wrong. A new extra that can be left out doesn't raise it, and extras Yomitori doesn't know are ignored.

Yomitori says which versions it understands in `<meta-data>` of the activity that takes the intent (`queryIntentActivities` with `GET_META_DATA`, then `activityInfo.metaData`), two ints:

| | |
|---|---|
| `de.niposch.yomitori.lookup.VERSION` | The newest one, now 1 |
| `de.niposch.yomitori.lookup.MIN_VERSION` | The oldest one, now 1 |

Without them it's a Yomitori from before its first release: too old.

An app knows its own newest and oldest version too, and sends `v`, the smaller of its newest and `VERSION`:

- `v` below the app's own oldest: Yomitori is too old. Offer to update Yomitori.
- `v` below `MIN_VERSION`: the app is too old. Offer to update it.
- Otherwise: send the intent as version `v` has it, with `v` in `…extra.VERSION`.

Yomitori checks the version it's sent again, and says which of the two apps to update if it can't take it, so an app that doesn't check isn't left without an answer.

**Opening the other app's update page**: start the action `de.niposch.action.CHECK_UPDATE` with `setPackage` (and the action under `<queries>`). Yomitori and Kikitori both have an activity for it. It only shows the page and installs nothing by itself. If it isn't there, or Yomitori isn't installed, open `https://github.com/niposch/yomitori/releases/latest`.

To change the version: `lookUpVersion` and `lookUpMinVersion` in `app/build.gradle.kts`, which the manifest and `LookUpTextActivity` both take it from.

## Languages, and whether it's ready

The same activity's `<meta-data>` has `de.niposch.yomitori.lookup.LANGUAGES`, the languages Yomitori looks words up in, as ISO 639-1 codes with commas between them (core's `Language.ALL`). Without it (before 6.7.0) it's `ja` alone. Don't send other languages.

To say in your setup whether a lookup would find anything, ask the provider `content://<Yomitori's application ID>.status`:

```kotlin
contentResolver.call(Uri.parse("content://de.niposch.yomitori.status"), "status", null, null)?.getStringArray("READY")
```

`READY` has the languages with a dictionary of words turned on, none of them if it's empty. The boolean `COMING` is true while a dictionary of words is being downloaded or added. The call may start Yomitori first, so make it off the main thread. Before 6.7.0 there's no such provider, and the call throws `IllegalArgumentException`.

## Lines translated on the phone

The same provider translates, with Firefox's models, if they're on the phone (*Settings → Downloads → Translation*):

```kotlin
contentResolver.call(uri, "translate", "en", Bundle().apply {
    putString("LANGUAGE", "ja")
    putStringArray("TEXTS", lines) // at most 100, of 500 characters each
})?.getStringArray("TEXTS")
```

The answer has as many texts, in the same order. It's null if the models aren't there, or for a language Yomitori doesn't know. Nothing is downloaded for it and nothing leaves the phone. It takes a moment for each line, so call it off the main thread, a few lines at a time.

## What's in the lines

For Kikitori's *Get ready*, and it may change: the same provider says which words and grammar are in a text's lines, so an app can show some of them before a video is watched. All three take a moment, so call them off the main thread. They return null in a Yomitori without them, or without what they need. `words` and `grammar` answer only Kikitori, as what someone knows is personal.

| Method | Given | Returned |
|---|---|---|
| `words` | `LANGUAGE` (any it looks words up in; before 6.9.0 only `ja`), `TEXTS` (at most 100, of 500 characters each) | `LINES` (the index in `TEXTS`), `STARTS` and `ENDS` (characters in it), `WORDS` (dictionary form), `READINGS`, `RANKS` (the place by the frequency dictionaries, 0 if they don't have it), `STATES` (how well it's known by its cards in Anki: -1 has none, 0 has one never studied, 1 to 6 as the dots in the results: under a week, 1–3 weeks, 3 weeks–2 months, 2–6 months, 6 months–1 year, longer) and the boolean `ANKI`: false if there's no Anki to go by, and -1 says nothing then |
| `meanings` | `WORDS`, `READINGS` (at most 100), `LANGUAGE` (left out, it's `ja`) | `MEANINGS`: the first sense in a few words, `""` if there's none |
| `grammar` | as `words` | `LINES`, `STARTS`, `ENDS`, `IDS`, `NAMES` (〜たことがある), `MEANINGS`, `LEVELS` (the JLPT's, 5 to 1; for Chinese the HSK's, 1 to 6; or 0). Not what's too plain to point out, nor what *Got it* was tapped on. Japanese needs the grammar hints' download |

The arrays go together: one entry in each for one word, or construction, in one line. Particles and names are left out.

## Closing it

Back, ✕, a swipe down or a tap beside the sheet closes the whole overlay, not only the sheet as over a screen, and your activity is resumed. Only from a word looked up in a definition does Back go to the word before first.

## The files

- They're `content://` URIs of a provider of yours, with `grantUriPermissions`. Put them in the intent's `ClipData` too: Android grants the right to read them only for the data and the clip, not for extras.
- **They needn't be ready.** `openFile` may return a pipe at once and write to it when the picture or the recording is done; Yomitori opens both straight away and reads them in the background. Close the pipe without writing if there won't be anything.
- A card waits up to 25 seconds for the sound, but only 0.7 for the picture. So have the picture first.
- Each lookup needs URIs of its own, not one that's used again.

## On the card

| Marker | |
|---|---|
| `{sentence-audio}` | The line said aloud. Its file is stored in Anki only if a field has the marker |
| `{screenshot}` and the other picture markers | The frame |
| `{sentence}` | The text |
| `{url}`, `{document-title}`, `{playback-time}` and what has them in it | The link, title and time. With *Settings → Anki → Video links open at the line* off, a YouTube link opens the video from its start |

## In the code

- `LookUpTextActivity` checks the intent, hands it on and closes. The right to read the files ends with it, so it opens them before it closes.
- `Moment` is what came with the text. `CaptureStore.showMoment` puts it where the overlay looks, and `CaptureStore.moment` is null for everything read from a screen.
- `LookupHost.sentenceAudio()` in `core` gives it to `CardCreator`.

Open ends: the picture is waited for on the main thread, which is why it gets so little time. Made as late as the sound is, it could have as long.
