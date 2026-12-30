# terjemah

Small offline translator CLI in Rust, built on
[tinytranslate](https://github.com/dkaraush/tinytranslate) by dkaraush
(the on-device translator now shipping experimentally in Telegram).

The binary ships with **no models**. You download only the languages you
need — a shared core pack (~24 MiB) plus ~10 MiB per language (gzipped) —
and after that, translation is fully offline. 82 languages, including
Indonesian (`id`) and Javanese (`jv`).

## Install

```sh
cargo install --git https://github.com/PatrickNoFilter/terjemah
```

Android: see [`android/`](android/) — a 3.7 MB APK with no bundled
languages; pick any of the 82 languages in the app and the packs download
on first use, then translation is offline. It also does **live speech
translation** (TinyASR): speak the source language and the transcript +
translation update as you talk. Speech packs (~30 MiB per language group,
from Hugging Face `TelegramMessenger/TinyASR`) also download on first use;
languages without a speech model (e.g. Javanese) say so in the app.

## Use

```sh
# Translate (packs download automatically on first use)
terjemah en id "The library opens at eight in the morning."
# Perpustakaan dibuka pukul delapan pagi.

terjemah id en "Pemerintah kota Salatiga mengumumkan acara malam tahun baru."
terjemah id jv "Terima kasih banyak, sampai jumpa besok pagi di pasar."

# Pipe text
echo "She didn't buy the ticket because the price had risen." | terjemah en id

# Pre-download languages (e.g. before going offline)
terjemah download en id jv

# See what's available / downloaded
terjemah langs
terjemah list
terjemah remove jv
```

Options: `--html` preserves Telegram formatting tags
(`<b>`, `<spoiler>`, `<blockquote>`, links, …), `--beam 1` is greedy/fast,
`--beam 4` (default) is best quality, `--formal` / `--informal` nudge the
register.

Packs are cached in `~/.local/share/terjemah/models`
(override with `TERJEMAH_HOME`).

## Notes

- First pair ≈ 45 MiB download; each extra language ≈ 10 MiB.
- Quality is strongest for major languages. Indonesian is good;
  Javanese works but is weaker (mixed krama/ngoko, occasional number or
  name errors) — treat it as a draft aid.
- Model packs are fetched from the tinytranslate repository
  (`raw.githubusercontent.com/dkaraush/tinytranslate`) and gunzipped
  locally. Nothing is sent anywhere during translation.

## License

Apache-2.0. tinytranslate and its model files are Apache-2.0 by dkaraush;
see [LICENSE](LICENSE).
