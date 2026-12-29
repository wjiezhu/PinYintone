# PinYintone

**See your Mandarin tones, not just hear them.**

PinYintone is a tone practice app for Mandarin learners. It records your voice, draws your pitch curve over a reference curve, and gives feedback on the shape of the tone.

普通话声调练习 App：录下你的发音，把音高画成曲线，和参考曲线叠在一起，方便你看出哪里不一样。

<img src="docs/images/practice-home.png" width="260" alt="PinYintone home screen with four practice modes: tones, free text, aspiration and saved words">

## What you can do with it

- **Tone practice:** listen, record, and compare two curves, or switch to a simpler colour view
- **Free text:** practise words and sentences you type in yourself
- **Aspiration practice:** pairs such as *b / p*, *d / t*, *g / k*
- **Six interface languages:** Chinese, English, French, Arabic, Spanish and Italian

The iOS app supports iOS 16 and later. An Android version is in [`android/`](android/).

## How scoring works

| Step | What happens |
|---|---|
| Pitch extraction | YIN, 75–500 Hz, on 16 kHz audio |
| Normalization | Per-recording z-score with a floor, so high and low voices are comparable |
| Shape comparison | Dynamic time warping (DTW) against a reference curve |
| Two extra checks | A first tone that falls, and other tones read flat, both fail whatever the DTW score |

Audio is analysed on the device. The iOS app uses Apple system frameworks only, with no third-party audio, chart or language libraries.

## The bug that taught me the most

An early version scored first tones **backwards**: the flatter, and so more correct, the reading, the worse the score. Normalization was dividing by a standard deviation close to zero, which blew tiny jitter up into a full-size curve.

Fixing that was not enough. Words with other tones could still pass when read completely flat, because normalization throws away *how much* the pitch moved. None of the DTW variants I compared fixed it, so I added a separate check on pitch range, measured in semitones.

| Synthetic test set, words that are not all first tone | Before | After |
|---|---|---|
| Flat readings rejected | 33% | 95% |
| Correct readings accepted | 97% | 97% |

Full write-ups, in Chinese: [first-tone scoring](docs/LEVEL_TONE_SCORING.md) · [flat-reading study](docs/SCORING_FLAT_READING_STUDY.md)

## Known limits

- **It often misses a single wrong syllable.** In the same test, only 26% of words with one wrong tone were rejected. Fixing this properly needs syllable alignment.
- **Thresholds are not yet calibrated on real learners.** They come from synthetic and text-to-speech audio.
- **The reference voice is system text-to-speech**, not a native-speaker recording.
- Scores are practice feedback. They do not measure proficiency.

## Research

The app supports an opt-in study for adult learners at HSK 1–3, with informed consent. Practice works the same whether or not someone takes part.

## Repository layout

| Folder | Contents |
|---|---|
| `PinYintone/` | iOS app (Swift, SwiftUI) |
| `android/` | Android app (Kotlin) |
| `backend/` | API and research data export (Python, FastAPI) |
| `testdata/scoring/` | Shared scoring cases that keep iOS and Android consistent |
| `docs/` | Scoring studies and design decisions |

Every pull request runs the backend tests and the iOS unit tests on three iOS versions.

## About

Made by [Joy](https://wjiezhu.github.io), who teaches Chinese as a second language. Code is written with AI assistance (Claude).
