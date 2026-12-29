# Yomitori inside Kikitori

Kikitori looks words up without the Yomitori app too. For that it's built with Yomitori's source, from this repository, as a git submodule. There's no copy of the code: what's changed here is changed in Kikitori once its submodule points to it.

## What's shared

Kikitori's module `:yomitori-engine` (`immersion/engine/` there) compiles all of `app` and `core`, with `BuildConfig.EMBEDDED` true. `Embedded.on` asks for that, and hides what the part doesn't have: reading the screen and pictures, the scanner's bubble and tile, handwriting's model, translation on the phone, and Yomitori's own updates. Its manifest lists only the lookup, the dictionaries, settings, Anki, characters and grammar.

- The part runs from Android 11, as Yomitori does. Kikitori itself runs from Android 7, and asks before it touches the part.
- Yomitori's resources are merged with Kikitori's. A name both have fails Kikitori's build: rename it here.
- Texts say Kikitori where they say Yomitori here, except those named `handover_…`, `sharing_…` and `translation_needs_yomitori`, which are about the other app.
- Sudachi's `MMap` is replaced, and its command line left out, as they can't be built for Android before 8.

## How the two talk

`Protocol.kt` has every name they use: actions, extras, the provider's methods and keys, versions and limits. Both apps are built from it, so there's nothing to keep the same by hand. The manifests can't use it; a test of Kikitori's (`HooksTest`) compares them with it.

**The installed apps can be of different ages**, whatever the source says. So:

- Add a name rather than change one or give it another meaning. Something missing has to be fine.
- Where that won't do, raise the version: `lookUpVersion` for the lookup ([lookup-intent.md](lookup-intent.md)), `HandOver.PROTOCOL` for the hand-over. The older app then asks for its update, or leaves the hand-over be.

**The check on GitHub.** The *Build* workflow builds Kikitori, with its tests, from each change here. If a change needs one in Kikitori too, make it on a branch of the same name there: the workflow takes that instead of `main`. Then release both.

## Whose dictionaries

With both apps installed, Kikitori uses Yomitori's dictionaries, settings and Anki setup, unless the user has it manage its own. Only Kikitori keeps which it is (`Sharing`). Its page *Dictionaries and Anki* shows and changes it, and Yomitori's settings link there.

The two hand each other what they have (`handover/`), so nothing is downloaded or set up twice:

| | |
|---|---|
| Yomitori comes to a Kikitori that has its own | Yomitori offers to take them over. The files move, and the two share from then on. Kikitori deletes its files only once all are in Yomitori |
| They share, and are to be separate | Kikitori copies Yomitori's, or the user picks others |
| They share, and Yomitori is uninstalled | Android deletes Yomitori's files with it. Kikitori has a copy of the settings and Anki setup, renewed about once a day while it's used, and the list of dictionaries, and offers to download the same ones |
| Kikitori is uninstalled | Yomitori has everything already |

`HandOverProvider` answers only the other of the two apps, known by the certificate it's signed with. A debug build trusts the other debug build if both were signed with the same key. If a hand-over fails, what came is removed, and the other app still has everything.
