# Looking up another app's text

An app that shows Japanese text of its own, such as a video player with subtitles, can hand Yomitori a text with one character tapped in it. Yomitori opens its overlay over that app, with the word looked up, as if it had read the text from the screen itself. A card made from it can have the video's frame, the line said aloud and a link to the moment.

It's made for Kikitori, a video player for learning a language, but any app may send it. This is version 1.

## The intent

Start an activity, from an activity of yours, with:

| | |
|---|---|
| Action | `de.niposch.yomitori.action.LOOK_UP` |
| Type | `text/plain` |
| Flags | `FLAG_GRANT_READ_URI_PERMISSION` if there are files. `FLAG_ACTIVITY_NO_USER_ACTION` keeps a video app from going into picture-in-picture, `FLAG_ACTIVITY_NO_ANIMATION` looks calmer |

Find the app by the action (`queryIntentActivities`, with the action under `<queries>` in your manifest) rather than by its package, as debug builds have another one, and set the component you found.

| Extra | Type | |
|---|---|---|
| `Intent.EXTRA_TEXT` | String | The text. The only one that must be there; at most 2,000 characters are used |
| `…extra.OFFSET` | int | The character tapped (a UTF-16 index), 0 if left out. The word it's in is looked up |
| `…extra.TEXT_BOUNDS` | int[4] | Where the text is on the screen: left, top, right, bottom, in pixels |
| `…extra.CHARACTER_BOUNDS` | int[4 × length] | The same for each character, for the highlight on the word. Zeros for one with no room, such as a line break. Ignored if the length doesn't match |
| `…extra.TITLE` | String | The video's title |
| `…extra.URL` | String | A link to the moment, http or https |
| `…extra.PLAYBACK_TIME` | String | The time in the video as people read it, `12:34` |
| `…extra.PICTURE` | Uri | The video's frame, without the subtitles: any picture Android can decode, up to 10 MB |
| `…extra.AUDIO` | Uri | The text said aloud: `audio/mp4`, `audio/mpeg`, `audio/ogg` or `audio/wav`, up to 10 MB |
| `…extra.VERSION` | int | 1. Not looked at yet |
| `…extra.LANGUAGE` | String | The text's language, `ja`. Not looked at yet |

`…extra.` is `de.niposch.yomitori.extra.`. Anything missing or senseless is left out, and the lookup goes on without it.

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
| `{url}`, `{document-title}`, `{playback-time}` and what has them in it | The link, title and time |

## In the code

- `LookUpTextActivity` checks the intent, hands it on and closes. The right to read the files ends with it, so it opens them before it closes.
- `Moment` is what came with the text. `CaptureStore.showMoment` puts it where the overlay looks, and `CaptureStore.moment` is null for everything read from a screen.
- `LookupHost.sentenceAudio()` in `core` gives it to `CardCreator`.

Open ends: the picture is waited for on the main thread, which is why it gets so little time. Made as late as the sound is, it could have as long.
