<div align="center">

<img src="docs/icon.svg" width="112" alt="Yomitori's icon: a red bird with よ on its belly">

# Yomitori 読み取り

**Read a language you're learning in any Android app. Tap a word, get its meaning.**

</div>

Yomitori reads the text on your screen, in apps, web pages, games, videos and manga, even where text can't be selected. Press its button, tap a word, and the dictionary opens over whatever you were reading.

| Tap a word | See it all | Translate the screen |
|:---:|:---:|:---:|
| <img src="docs/screenshots/tap.png" width="240" alt="A word tapped on a Japanese page, with its reading and meaning in a small sheet"> | <img src="docs/screenshots/lookup.png" width="240" alt="The sheet pulled up: the sentence, the grammar in it and the dictionary's entries"> | <img src="docs/screenshots/translate.png" width="240" alt="The same screen with English drawn over the Japanese"> |

| Search | Pictures and manga | Write a kanji |
|:---:|:---:|:---:|
| <img src="docs/screenshots/search.png" width="240" alt="The search page: tabesaserareta typed in romaji finds 食べる"> | <img src="docs/screenshots/manga.png" width="240" alt="A word looked up in a manga page's speech bubble"> | <img src="docs/screenshots/write.png" width="240" alt="駅 written with a finger, and its entry in the kanji dictionary"> |

## Languages

Yomitori looks words up in 18 languages: Japanese, English, Spanish, French, German, Italian, Korean, Chinese, Portuguese, Russian, Dutch, Swedish, Turkish, Polish, Greek, Ukrainian, Czech and Indonesian. Learn one or several, each with its own dictionaries, voice and Anki deck. Words are explained in your main language where there's a dictionary for it, and in English otherwise.

It began with Japanese, which still has the most. Chinese has handwriting, character pages and hints for grammar patterns too, and Korean hints for its endings.

## What it does

- **Looks words up in place.** Tap a word, or swipe across exactly the characters you want. Conjugated forms work too: 食べさせられなかった finds 食べる, and *allons* finds *aller*.
- **Reads pictures.** Text in games, videos, manga and photos is recognised on the phone, vertical Japanese as well.
- **Uses your dictionaries.** It takes the same zip files as [Yomitan](https://github.com/yomidevs/yomitan), and downloads a good set for you with one button.
- **Explains grammar.** In Japanese and Chinese it names the pattern a word is in, such as ～わけじゃない or 虽然…但是…, and has a guide to all of them to browse. In most other languages it shows a word's gender, plural and conjugation.
- **Translates** a sentence or the whole screen, on the phone.
- **Makes Anki cards** with the word, its sentence, audio and a screenshot, through AnkiDroid or AnkiConnect. The app sets it up with you, and it's optional.
- **Works offline** once the dictionaries and extras are downloaded.

## Videos, with Kikitori

[Kikitori](https://github.com/niposch/kikitori) is a video player for learning a language, made to go with Yomitori. Tap a word in its subtitles and Yomitori opens over the video. It also works by itself; with both installed, they share dictionaries, settings and Anki setup, whichever you had first. The Anki card gets the video's frame and the line as it was said.

## What leaves your phone

Your screen is read on the phone, and screenshots never leave it by themselves. Two things ask the internet about single words: example sentences under a result (Immersion Kit, Tatoeba) and the speaker button (JapanesePod101). You can turn both off under *Anki → Cards* and *Audio*. When you open it, at most once an hour, Yomitori asks GitHub whether there's a newer version, and about once a day for newer grammar texts, which you can turn off under *App update*. Sharing text, online translation services such as DeepL, and an Anki on another computer only get text when you set them up or use them.

## Get started

You need Android 11 or newer.

1. **Install it.** Download the newest `yomitori-….apk` from the [releases](https://github.com/niposch/yomitori/releases/latest) and open it. Later versions install from the app itself.
2. **Choose your languages.** Open Yomitori, say what you're learning and what you speak, and download the dictionaries it suggests.
3. **Let it read the screen.** Turn on *Yomitori screen text* in Android's accessibility settings.
   If the switch is greyed out, tap it once all the same, then open Yomitori's *App info*, tap ⋮ and choose *Allow restricted settings*.
4. **Try it.** Open anything in a language you're learning, press the floating bird and tap a word.

If the button disappears after a while, your phone has stopped the app to save battery: allow Yomitori to run in the background.

[The guide](docs/guide.md) covers everything else: gestures, Anki card formats, profiles, audio, backups.

## Coming from Hiroi

Yomitori installs next to Hiroi as an app of its own. Export your settings, dictionaries and saved screens in Hiroi and import them in Yomitori. Anki cards made with Hiroi keep working.

## Build it

The build runs in a container, so you don't need the Android SDK. With [Podman](https://podman.io):

```bash
./podman-build-apk.sh
```

or with Docker:

```bash
docker build -f Containerfile.android --target out -o build/outputs .
```

The APKs land in `build/outputs`. The first build downloads a few GB. [Building](docs/building.md) has the details, the tests and an emulator to try it in.

The debug APK installs beside the released app, as *Yomitori Debug*, with its own data. [Releasing](docs/releasing.md) says how a version gets published.

## Based on Hiroi

Yomitori is a fork of **[Hiroi 拾い](https://github.com/kvth/hiroi) by Kevin Thomas**, and most of what it can do comes from there. This fork is about being simpler to use: nothing drawn over the original picture, swiping to select, a short setup and calmer pages, plus grammar hints and a button of its own. It isn't made or endorsed by Hiroi's author, so please report problems with Yomitori here, not there.

It also builds on [Yomitan](https://github.com/yomidevs/yomitan), [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR), [kanjirecog](https://github.com/quen/kanjirecog), [Firefox Translations](https://github.com/mozilla/translations), [jplens](https://github.com/charlie-1206/jplens), [Sudachi](https://github.com/WorksApplications/Sudachi) and others: see [the credits](docs/credits.md).

## License

[GPL-3.0-or-later](LICENSE). Copyright (C) 2026 Kevin Thomas (Hiroi), changes copyright (C) 2026 niposch. Some bundled data has licenses of its own, listed in [the credits](docs/credits.md).
