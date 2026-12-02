# FlowState Development Roadmap

**Product direction:** School-first productivity manager  
**Design direction:** Minimal, consistent with the existing native Jetpack Compose app  
**AI role:** Manager — may analyze, suggest, and prepare changes, but must not silently create, edit, or delete user data. User approval remains required for AI-proposed mutations.  
**Working branch:** `feature/legacy-native-ports`

## Current priority: Google integration
Finish and validate the existing two-way Google Calendar relay before beginning feature implementation. Preserve the existing spreadsheet, Gmail reminder trigger, and deployment URL where possible. Rotate the previously exposed token before deploying the upgraded Apps Script. Test pull, push, duplicate prevention, update behavior, and existing email reminders. Do not claim device-level verification based only on CI.

## Feature roadmap

### Phase 1 — Daily planning and school workflow
1. **Daily AI Briefing** — A concise daily overview of classes/events, deadlines, reminders, and suggested priorities. Show source data and allow the user to inspect details; never fabricate missing schedule information.
2. **Smart Assignment Prioritizer** — Rank tasks using due date, importance, estimated effort, and user-selected priority. Explain why an item is ranked highly and let the user override the ranking.
3. **Automatic Study Planner** — Propose study blocks based on deadlines, available calendar time, and estimated effort. Preview changes before adding calendar blocks.
4. **Screenshot-to-Assignment** — Use image input/OCR plus AI extraction to draft title, class, due date, and instructions. Show a review screen; require approval before saving.
5. **Assignment Breakdown** — Turn a selected large assignment into editable subtasks with suggested time estimates. Require approval before creating subtasks.

### Phase 2 — Progress and focus
6. **Grade Goal Calculator** — Calculate target grades from user-entered grade weights/current scores and clearly show assumptions and missing information.
7. **Focus Mode** — Focus timer, configurable work/break intervals, session history, and optional links to a selected task. Timer must remain reliable across app lifecycle changes.
8. **Habit and Streak Tracker** — User-defined recurring habits, completion history, and streaks. Make missed days recoverable/editable; avoid punitive design.
9. **Weekly Productivity Report** — Summarize completed/overdue tasks, study sessions, and trends from available local data. Clearly distinguish measured data from estimates.
10. **Smart Reminder Escalation** — Offer configurable reminder stages for incomplete tasks approaching a deadline. Avoid duplicate notifications and respect quiet hours.

### Phase 3 — Google and data reliability
11. **Two-Way Google Tasks Sync** — Investigate Google Tasks API support, OAuth scopes, mapping, duplicate handling, and conflict behavior before implementation. Keep Calendar sync separate and preserve approval/sync controls.
12. **Google Drive Attachments** — Allow linking or selecting Drive files for classes and assignments, with explicit permissions and clear offline behavior.
13. **Automatic Calendar Cleanup** — Detect likely duplicate, stale, or conflicting events and present proposed actions. Never auto-delete or silently rewrite calendar data.
14. **Backup and Restore Dashboard** — Display last backup/sync status, provide manual backup/restore controls, and verify backup contents before restore. Protect existing local data and provide confirmation for destructive restores.

### Phase 4 — Integration polish
15. **Smart Schedule Conflict Detection** — Detect overlaps between events, deadlines, and proposed study sessions; explain conflicts and offer editable resolutions. This may be developed earlier if needed by the Study Planner, but should receive its own final validation pass.

## Engineering and quality gates
- Work only on `feature/legacy-native-ports`; never push feature work to `main` or `FlowStateFinal-Backup`.
- Inspect existing architecture and data models before each feature; prefer native Kotlin/Jetpack Compose and existing Room persistence.
- Implement one feature at a time, with focused unit tests and a full CI build before moving on.
- Preserve existing user data, package ID, signing configuration, Gemini integration, embedded/offline AI experiments, and Google reminder workflow.
- Keep AI-generated writes behind the existing review/Approve flow. No silent destructive operations.
- Add migrations for schema changes and test upgrade paths where applicable.
- Distinguish CI/build verification from real-device testing; do not claim a feature works on-device until tested there.
- Movie Hub remains intentionally deferred until the productivity roadmap is complete.
