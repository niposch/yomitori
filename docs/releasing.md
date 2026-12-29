# Releasing Yomitori

A release is a tag. Push `v1.2.3` and [the workflow](../.github/workflows/release.yml) tests that commit, builds it, signs the APK and publishes it on GitHub, where the app finds it as an update.

## Making one

1. Give the version its heading and points in [CHANGELOG.md](../CHANGELOG.md). That's where the app's version comes from, and its text becomes the release's.
2. Commit, push to `master`, and wait for the *Build* workflow to pass.
3. Tag that commit and push the tag:

   ```bash
   git tag v1.2.3
   git push <remote> v1.2.3
   ```

The workflow stops if the tag isn't the changelog's newest version or isn't on `master`. It takes about half an hour. Published versions stay as they are: a mistake is fixed with a new patch version.

A release has the APK, `SHA256SUMS`, and `update.json`, which the app reads (`AppUpdate` in `core`): the newest version, where its APK is, and its hash. The app takes *the latest* release, so a pre-release isn't offered to anyone.

## Kikitori

Kikitori is built with this source ([embedding.md](embedding.md)), and gets what's new when its submodule `yomitori` is moved to the new version and it's released too. Do that when a release here changes the lookup, the dictionaries, Anki or the hand-over. If it raises `lookUpVersion` or `HandOver.PROTOCOL`, release both on the same day, Yomitori first.

## The key

Android installs an update only if it's signed with the same key as the version on the phone. Yomitori's certificate has this SHA-256:

```
AB:39:D3:44:4D:2D:D9:22:93:B5:9D:64:8C:A6:30:A1:79:1B:F8:E7:AD:3E:7A:FC:03:B5:6B:9E:60:60:CB:64
```

`apksigner verify --print-certs yomitori-1.2.3.apk` shows an APK's. `gh attestation verify yomitori-1.2.3.apk -R niposch/yomitori` says which commit and workflow run it was built by.

- The key is in no repository. niposch has it, with a backup; GitHub has it as secrets of the `release` environment (`RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`), which only a `v*` tag's workflow can use.
- The build itself, with Gradle and everybody's libraries, runs in a job without the key. A second job only takes the unsigned APK, signs it with Android's `apksigner`, checks it and publishes it.
- The workflows' actions are pinned to commits.

If the key is lost, nobody can update any more without uninstalling first.

## Trying updating out

`docker build` with `--build-arg RELEASES=<address>/` makes an app that looks for its updates there: `<address>/latest/download/update.json`, with the APK under `<address>/download/`.
