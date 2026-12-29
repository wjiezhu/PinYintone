# PinYintone

**See your Mandarin tones, not just hear them.**

Record a word, and PinYintone draws your pitch curve over a reference, so you can see where they differ.

声调练习 App：把你的音高画成曲线，和参考曲线叠在一起，看出哪里不一样。

<img src="docs/images/practice-home.png" width="260" alt="PinYintone home screen with four practice modes: tones, free text, aspiration and saved words">

- **Practice:** tones, your own text, and aspiration pairs such as *b / p*
- **Languages:** Chinese, English, French, Arabic, Spanish, Italian
- **Platforms:** iOS 16 or later, and [Android](android/)

## How scoring works

Pitch is extracted with YIN, normalized per recording, and compared with the reference using dynamic time warping (DTW). Audio is analysed on the device.

Shape alone was not enough: words with rising, dipping or falling tones could pass when read flat, because normalization hides how much the pitch moved. A separate check on pitch range fixed most of it.

| Synthetic test set, words that are not all first tone | Before | After |
|---|---|---|
| Flat readings rejected | 33% | 95% |
| Correct readings accepted | 97% | 97% |

Details, in Chinese: [flat readings](docs/SCORING_FLAT_READING_STUDY.md) · [first tones](docs/LEVEL_TONE_SCORING.md)

**Known limits:** one wrong syllable in a word is often missed (26% rejected in the same test). Thresholds are not yet calibrated on real learners, and the reference voice is text-to-speech. Scores are practice feedback, not a measure of proficiency.

## Code

`PinYintone/` iOS (Swift) · `android/` (Kotlin) · `backend/` (Python, FastAPI) · `docs/` design decisions

Made by [Joy](https://wjiezhu.github.io)
