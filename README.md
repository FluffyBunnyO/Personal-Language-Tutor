# Profe: your personal AI language tutor

An Android app with a Claude-powered tutor for any language (or several at once). It remembers your progress between lessons, nudges you every day at the time you're most likely to practise, and has a home-screen widget showing your streak.

## What it does

| | |
|---|---|
| **Languages** | Pick one or more languages on first launch (Spanish, French, Italian, Portuguese, German, English, Japanese, Korean, Mandarin, and more, or type your own), each with a regional variety and your current level. Every language has its own tutor memory, words, mistakes and history; switch with the chips at the top. Your streak counts across all of them. Add or remove languages in Settings. |
| **Lessons** | Each lesson starts with a quick survey: how much time you have (5–30 min) and what to talk about (personalized suggestions, *"No sé, sorpréndeme"*, or *Otro…* to type your own). Then you chat in Spanish, typing or by voice. |
| **Guided mode (beginners)** | Pick *Guided (multiple choice)* when starting a lesson (on by default for languages set to Beginner). Profe explains in your explanation language, teaches a few words at a time, and ends each turn with 2–4 answers to tap, with instant ✓/✗ and an "I'm not sure" option. Typing or speaking is one tap away. |
| **Practice sets** | Duolingo-style exercise runs: multiple choice, word tiles (build the translation), match pairs, fill in the blank, and listen-and-choose. One Claude call generates a set tailored to your level, mistakes and review words; answers are checked instantly on the phone, with a progress bar and explanations. Wrong answers feed your mistake list and new words go into your deck. |
| **Tutoring style** | Conversation first, pitched just above your level. It makes short, selective corrections (`✏️` lines), offers more natural phrasings (`💡`), glosses new words in **bold**, and mixes in role-plays and mini challenges. It paces itself to your time budget and wraps up when time is up. |
| **Memory** | After every lesson Claude writes a structured report. The app uses it to update your learner notes (goals, interests, weak spots), your estimated CEFR level, your recurring mistake patterns and your vocabulary deck. The next lesson's tutor reads all of this. You can read and edit the notes under *Progreso → Lo que Profe sabe de ti*. |
| **Vocabulary** | New words go into a spaced-repetition deck (SM-2 style flashcards). Due words are also woven into your next conversation. |
| **Smart reminders** | A daily notification goes out about 15 minutes before the time you usually practise. The time is learned from when you start lessons, when you tap reminders and when you snooze them ("Más tarde" = later). Recent days and the same kind of day (weekday vs weekend) count more. There's one follow-up nudge in the evening if you haven't practised, and quiet hours are respected. |
| **Widget** | Home-screen widget (2×2, resizable) with your streak, whether today is done, a word of the day and minutes this week. Tap it to start a lesson. |
| **Dashboard** | Streak, lessons, level, words learned, a 12-week activity heatmap, minutes per week, level trend, top mistakes, API spend vs budget, and full lesson history with transcripts. |
| **Voice mode** | Push-to-talk: hold the 🎤 while you speak and release when done (it keeps listening through pauses). Speech-to-text uses your phone's recognizer and read-aloud replies. Spanish is read with a dialect-matched Spanish voice and explanations with an English (explanation-language) voice. Symbols like "(" or "…" are never read out. |
| **Tap a word** | Tap any Spanish word in a tutor message for a popup with its translation, dictionary form, a short note and an example. One tap adds it to your word deck. |
| **Settings** | Model choice, your name, Spanish variety (Latin American, Mexican, Castilian, Rioplatense…), explanation language (or Spanish-only immersion), daily goal, reminders, speech speed, monthly budget, backup export/import. |

## Billing: how paying for Claude works

**Your Claude.ai subscription (Pro/Max) can't be used by other apps.** It only covers claude.ai, the Claude apps and Claude Code. Apps you build call the **Claude API**, which is billed separately as prepaid, pay-as-you-go credits in the [Anthropic Console](https://console.anthropic.com). For one person doing one lesson a day, that's cheap:

| Model (switchable in Settings) | Rough cost, 15 min/day |
|---|---|
| Claude Opus 5.5 (default, best tutor) | ≈ $10 / month |
| Claude Sonnet 5.5 | ≈ $5 / month |
| Claude Haiku 5.5 | ≈ $0.30 / month |

These are estimates. The app tracks real token usage per lesson and shows your actual spend in *Progreso* and on Home. Prompt caching is enabled to keep repeat-context costs low.

Setup:
1. Create an account at [console.anthropic.com](https://console.anthropic.com), add a payment method, and buy a small amount of credit (e.g. $10).
2. **Set a monthly spend limit** in the Console (*Settings → Limits*). That's your hard cap. The in-app budget is only a warning.
3. Create an API key (*Settings → API keys*) and paste it in the app under *Ajustes → Claude API key*.

The key is stored encrypted with the phone's hardware keystore. It's never in the APK or the repo.

## One-click deploy to your phone

```
git push  ──►  GitHub Actions builds a signed APK  ──►  GitHub Release  ──►  Obtainium on your phone updates it
```

### One-time setup (about 5 minutes, all in the browser)

1. **Push this project** to your GitHub repo's `main` branch.
2. **Add one secret** on GitHub: *repo → Settings → Secrets and variables → Actions → New repository secret*.
   - Name: `PROFE_SIGNING_PASSPHRASE`
   - Value: a long random passphrase (12+ characters, e.g. generated by your password manager). **Save it in your password manager.**

   On the first build, GitHub Actions creates the app's signing key, encrypts it with this passphrase, and commits it as `signing/profe.jks.enc`. Every later build reuses it, which is what lets Android install new versions as updates. If you lose the passphrase, you'd have to uninstall and reinstall the app (export a backup first).
3. **Trigger a build**: *Actions → Build & release APK → Run workflow* (or push any commit). After about 5 minutes a release `v1.0.N` with `profe-1.0.N.apk` appears under *Releases*.
4. **On your phone**, install [Obtainium](https://github.com/ImranR98/Obtainium) and add the app with your repo URL. For a private repo, create a GitHub fine-grained personal access token (*GitHub → Settings → Developer settings → Fine-grained tokens*, only this repo, *Contents: read-only*) and paste it in Obtainium's settings under GitHub. Install, then allow notifications when Profe asks.
5. Long-press your home screen → *Widgets* → **Profe** to add the streak widget.

### Every deploy after that

Push to `main` (or tap **Run workflow** in the GitHub mobile app), then tap **Update** in Obtainium. Your data stays on the phone across updates.

**Alternative:** with Android Studio and USB/Wi-Fi debugging, run `./scripts/install-usb.sh`.

## Your data

- Everything lives on the phone in `files/profe/` as plain JSON: one `state.json` plus one transcript file per lesson.
- It's included in Android's automatic Google backup. The API key is excluded; you re-enter it on a new phone.
- *Ajustes → Copia de seguridad* exports and imports a single JSON file.
- The lessons themselves are processed by the Anthropic API under your API account.

## Project layout

```
core/   Pure Kotlin (no Android). Unit-tested anywhere with `./gradlew -p core test`.
        Models.kt          data model (lessons, vocab, mistakes, profile/memory, settings)
        ProfeStore.kt      JSON-file persistence + backup bundle
        ProfeRepository.kt domain operations; folds lesson reports into long-term memory
        Prompts.kt         tutor system prompt, per-lesson notes, report prompt + JSON schema
        TutorClient.kt     Claude calls via the official Anthropic Java SDK (streaming, structured outputs, caching)
        ReminderPlanner.kt learns your best reminder time
        Srs.kt, Stats.kt   spaced repetition, streaks, charts data, cost
app/    Android (Jetpack Compose + Glance widget)
        ui/                screens: Home, Survey, Lesson, Summary, Progress, Words, Settings
        reminders/         AlarmManager scheduling, notification, snooze, boot re-arm
        widget/            home-screen widget
        speech/            text-to-speech; speech input uses the system recognizer
.github/workflows/  release.yml (main → signed APK release), ci.yml (other branches)
```

How Claude is called:
- **Lesson turns** stream from the chosen model at `effort: low` (snappy chat). The system prompt is the stable tutor rules plus the lesson notes, and stays byte-identical for the whole lesson so it's prompt-cached. Time cues ("2 minutes left", "time is up") go to the tutor as mid-conversation system messages.
- **End-of-lesson report** uses structured outputs (a JSON schema) at `effort: medium`.
- On Opus and Sonnet, the server-side refusal fallback (`fallbacks: "default"`, beta) is enabled. If the API ever rejects that parameter, the client turns it off automatically.

Optional live test against the real API (spends a few cents):
```bash
PROFE_LIVE_TEST=1 ANTHROPIC_API_KEY=sk-ant-... ./gradlew -p core test --tests '*LiveApiTest*' -i
```

## Ideas for later

- Pronunciation feedback (send audio to a speech model)
- A weekly progress email/summary
- "Story mode": a continuing narrative across lessons
- Import words from things you read (share-to-Profe intent)
