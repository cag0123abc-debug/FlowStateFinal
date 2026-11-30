# FlowState native feature migration

## Branch and source of truth

- Working branch: `feature/native-feature-migration`
- Base: `feature/gemini-optimization`
- Gemini integration ancestry: `feature/cloud-ai-hybrid`
- Legacy feature reference: `feature/flowstate-final-update`
- Original PWA source: `cag0123abc-debug/FlowState` (`flowstate.html`)

This migration keeps the Kotlin + Jetpack Compose app native. The legacy HTML/PWA is a behavioral and data-format reference only; it is not to be embedded in a WebView as the main application.

## Current native foundation

- Jetpack Compose UI and Kotlin application.
- Room database with `flow_items`, `flow_classes`, and `flow_metadata`.
- Item and class records retain their original JSON in `legacyJson`.
- The backup importer uses an atomic Room transaction and upserts records rather than clearing the database.
- The importer preserves the complete legacy backup JSON and legacy settings in metadata, including fields not yet represented by native screens.
- Gemini cloud AI and optional imported on-device Gemma remain separate from the feature migration.

## Legacy feature inventory

The most complete legacy implementation is `feature/flowstate-final-update` (123 KB `index.html`, plus recurrence and Google sync modules). It contains:

1. **Organization and records**
   - Home, School, Work, DEYC, and Personal spaces.
   - Assignments, tasks, events, notes, summaries, priorities, categories, class association, due dates, completion, and detail/edit/delete flows.
   - Search across items, notes, recordings, classes, and bookmarks.
   - Expandable long-form notes, summaries, and transcripts.

2. **Calendar and reminders**
   - Monthly calendar and day agenda, upcoming list, and calendar-file import/export.
   - Daily, weekly (multiple weekdays), monthly (day-of-month and ordinal weekday), and yearly recurrence.
   - Custom repeat intervals, end dates or occurrence counts, skipped dates, and moved single occurrences.
   - Scope controls for one occurrence, this-and-following, or the entire series.
   - Per-item reminders and reminder export.

3. **Classes**
   - Class books with title, subtitle, cover image, color, sticker/emoji, font, and ordering.
   - Class-specific work and notes.

4. **Google Calendar**
   - User-owned Google Apps Script relay with a private token.
   - FlowState-to-Google push and Google-to-FlowState pull.
   - Offline queue, periodic pull, source labels, event identity markers, duplicate matching, and local-newer conflict protection.
   - ICS import/export as a manual alternative.

5. **Recordings and transcripts**
   - Android share-sheet import for audio and transcript files.
   - Copy shared audio into app-owned storage.
   - Paste/import transcripts, expandable transcript and summary views, offline task extraction, and review-before-adding extracted tasks.
   - Optional user-configured AI summarization.

6. **Personalization and dashboard**
   - Reorderable dashboard sections (today, mini-calendar, class books, next 14 days, notes, recordings, decorative widget).
   - Font family and text size, text/calendar colors, per-section backgrounds, background images, motion preference, focus mode.
   - Image library/collections and daily or random decorative image widgets.
   - Do-not-disturb and notification preferences.

7. **Browser and utilities**
   - In-app browser, navigation/search, bookmarks, and external-browser fallback.
   - Quick add, schedule templates, focus timer, and backup/restore.

## Migration stages

### Stage 0 — Safety and compatibility (current)
- Keep the Gemini optimization branch and working installed app untouched.
- Preserve the distinct debug package ID `com.flowstate.app.ai`.
- Keep the existing Room database and use additive schema migrations only.
- Never clear the database during backup import or feature rollout.
- Keep unknown legacy fields in `legacyJson` and the full backup metadata until they have a native owner.
- Add automated tests for date, recurrence, import, and sync logic before wiring UI.

### Stage 1 — Native calendar and recurrence
- Add a native monthly calendar, selected-day agenda, and upcoming view.
- Port recurrence semantics from `recurrence.js` into tested Kotlin domain code.
- Support daily, weekly multiple weekdays, monthly day-of-month, yearly, intervals, UNTIL/COUNT, EXDATE, and per-occurrence overrides. Defer monthly ordinal-weekday presets for now.
- Support editing/deleting one occurrence, this-and-following, or the full series.
- Keep recurrence payloads compatible with legacy backup JSON and Google RRULEs.
- Add event/task/note create, edit, complete, and delete flows without changing existing IDs.

### Stage 2 — Native classes, notes, and dashboard
- Class-book editor and reorder controls with cover images and visual metadata.
- Rich expandable notes and summaries.
- Search and configurable dashboard sections.
- Bring over visual preferences (fonts, colors, backgrounds, motion) while keeping native Compose components.

### Stage 3 — Google Calendar and reminders (native sync foundation started)
- Reuse the existing relay protocol and user-owned Apps Script deployment; do not introduce embedded credentials.
- Native connection screen, relay test, manual pull/push, event merge/deduplication, and Android Keystore-backed credential storage are implemented on this branch.
- A WorkManager job is scheduled for two-way sync every 15 minutes while online.
- Still required: connect native create/edit/delete to sync operations, make outbound retries durable per change, add sync history/error visibility, and verify recurring-series behavior.
- Preserve manual ICS import/export.
- Verify that the user's existing reminder workflow is not silently replaced or disabled.

### Stage 4 — Samsung share-sheet media workflow
- Native Android share receiver for Samsung Voice Recorder audio and Transcript Assist text.
- Copy audio to app-private storage, handle large files and permission lifetimes, and avoid private Samsung APIs.
- Store transcript, summary, and extracted tasks with review before creating tasks.
- Keep recording/audio features independent of Gemini chat; use the configured AI engine only when the user explicitly asks for AI summarization.

### Stage 5 — Browser and optional utilities
- Secure browser screen with external fallback and bookmarks.
- Focus timer, schedule templates, image library/widgets, and remaining small utilities.
- Add only after core task/calendar/data flows are stable.

## Compatibility and acceptance checks

- Import a copy of a real legacy backup into a clean test install; verify item, class, settings, recurrence, reminders, transcripts, bookmarks, and unknown metadata survive.
- Import into a database containing existing records; verify existing data is not erased and duplicate IDs update deterministically.
- Reopen the app after each migration and verify data remains.
- Verify recurrence dates around month/year boundaries, leap years, daylight-saving transitions, COUNT/UNTIL, EXDATE, and moved occurrences.
- Test sync with duplicate events, offline queue/retry, conflicting edits, and recurring series.
- Build and install only as the separate `com.flowstate.app.ai` package; do not replace the user's working FlowState install.
- Keep each feature stage on this branch with a successful Android build and focused tests before proceeding to the next stage.

## Current priority

Finish and verify the native Google sync foundation already in progress, then connect it to native calendar create/edit/delete. Continue Stage 1 event workflows in parallel without exposing deferred ordinal-weekday recurrence presets.
