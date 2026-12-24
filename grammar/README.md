# Grammar

What Yomitori says about grammar, in the guide (*Grammar* on the home screen) and under a word, is in these files, one for each language. Corrections and additions are welcome, and need no programming.

The app comes with a copy and looks for newer files here about once a day, so a change on `master` reaches everyone without a new version of the app.

## An entry

```markdown
# N5

## 〜たい
the speaker wants to do something (want to ~)

- Form: Verb (masu-stem) + たい
- Example: 日本へ行き**たい**。 = I want to go to Japan.
- Find: `たい:助動詞`
- Id: `tai`
```

- `# N5` is the tab of the guide the entries below it are in: a level, or a kind of form (*Verbs*, *Cases*).
- `## 〜たい` is its name. `／` separates two ways to write it.
- Then comes what it means, in plain and short words.

| Field | |
| --- | --- |
| `Id` | What the app remembers it by, also for *Got it*. Every entry has one, no two have the same, and it **never changes**. |
| `Example` | A sentence, ` = ` and its translation. The first one is shown. The form in it can be in `**bold**`; for the languages whose entries have English names (*Past*, *Genitive*) it has to be. A link to where the sentence is from can come after it: `[Tatoeba](https://tatoeba.org/sentences/show/123)`. |
| `Form` | How it's formed. |
| `Find` | Japanese and Chinese only: what finds it in a sentence. There can be several, and one is enough. |
| `Check` | Another sentence it must be found in, for the tests. |
| `Source` | Where the entry is from, if not from what the top of the file says. |

`<!-- … -->` is a note for whoever edits the file. The app leaves it out.

**Japanese** `Find`s describe one word after another, as [Sudachi](https://github.com/WorksApplications/Sudachi) splits them: `て|で:接続助詞 ください|下さい` is て or で as a conjunctive particle, then ください. All that's possible is explained at `JplensSequence` in [JplensRules.kt](../core/src/main/kotlin/de/niposch/yomitori/japanese/JplensRules.kt).

**Chinese** ones are regular expressions, and match traditional characters too: `的[时時]候`.

**Korean** entries are found by their name, which is the ending as the Korean dictionary calls it.

**The other languages'** entries belong to the forms the dictionaries name, by their ids. New ones show in the guide, but only the app's code can point them out in a word.

`forms.md` has the short texts for the tables of a word's forms, where a language's own file has none.

## Where texts come from

Please only add what may be shared under the GPL: your own words, or sources such as [Tatoeba](https://tatoeba.org) (CC BY), [Wiktionary](https://www.wiktionary.org) (CC BY-SA) or CC0, with their link. Many textbooks and grammar sites don't allow it.

## Checking a change

`./gradlew :core:test --tests '*GrammarFilesTest' --tests '*GrammarTest' --tests '*HintsTest'` says if a file can't be read, an id is there twice, or a sentence isn't found by its own entry. The app itself never takes a file it can't read, and keeps the one it has.

## When the app needs an update first

Fields the app doesn't know are ignored, so most additions are safe. If an entry would be wrong in older versions of the app, raise the number in `Format: 1` at the top of the file together with `GrammarFiles.FORMAT`. Older versions then keep the file they have, and say in the guide that an update has more.
