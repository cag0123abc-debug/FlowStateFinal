/**
 * FlowState Google Calendar relay.
 * Deploy as a Web App (execute as the script owner; access: anyone with the URL).
 * Store FLOWSTATE_TOKEN in Project Settings > Script Properties before deployment.
 * Existing FlowState Items rows and checkFlowStateReminders trigger are preserved.
 */
const FLOWSTATE_EMAIL = "flowstate0123@gmail.com";
const SHEET_NAME = "FlowState Items";
const TOKEN_PROPERTY = "FLOWSTATE_TOKEN";
const SPREADSHEET_PROPERTY = "FLOWSTATE_SPREADSHEET_ID";

function setupFlowState() {
  const sheet = getFlowStateSheet_();
  ScriptApp.getProjectTriggers().forEach(trigger => {
    if (trigger.getHandlerFunction() === "checkFlowStateReminders") ScriptApp.deleteTrigger(trigger);
  });
  ScriptApp.newTrigger("checkFlowStateReminders").timeBased().everyMinutes(1).create();
  MailApp.sendEmail(FLOWSTATE_EMAIL, "FlowState connection test",
    "Your FlowState Google connection is authorized. Gmail reminders are ready for app integration.");
  Logger.log("FlowState setup completed. Sheet: " + sheet.getParent().getUrl());
}

function doPost(e) {
  try {
    const data = JSON.parse((e && e.postData && e.postData.contents) || "{}");
    const expected = PropertiesService.getScriptProperties().getProperty(TOKEN_PROPERTY);
    if (!expected || data.token !== expected) return output({ success: false, error: "Unauthorized" });
    if (data.action === "test") return output({ success: true, message: "FlowState relay authorized.", calendar: resolveCalendar_(data.calendar).getName() });
    if (data.action === "upsert") {
      if (!data.item || !data.item.id) return output({ success: false, error: "Missing item or item ID." });
      saveFlowStateItem_(data.item, data.calendar);
      return output({ success: true, message: "Item synchronized." });
    }
    if (data.action === "delete") {
      if (!data.id) return output({ success: false, error: "Missing item ID." });
      deleteFlowStateItem_(data.id, data.calendar);
      return output({ success: true, message: "Item deleted." });
    }
    if (data.action === "pull") {
      const events = pullCalendarEvents_(data.calendar);
      return output({ success: true, items: events, pulled: events.length });
    }
    return output({ success: false, error: "Unknown action." });
  } catch (error) {
    console.error(error);
    return output({ success: false, error: String(error) });
  }
}

function resolveCalendar_(nameOrId) {
  const value = String(nameOrId || "").trim();
  if (value) {
    const byId = CalendarApp.getCalendarById(value);
    if (byId) return byId;
    const byName = CalendarApp.getAllCalendars().find(c => c.getName() === value);
    if (byName) return byName;
  }
  return CalendarApp.getDefaultCalendar();
}

function pullCalendarEvents_(calendarName) {
  const calendar = resolveCalendar_(calendarName);
  const now = new Date();
  const start = new Date(now.getTime() - 90 * 24 * 60 * 60 * 1000);
  const end = new Date(now.getTime() + 365 * 24 * 60 * 60 * 1000);
  return calendar.getEvents(start, end).map(event => {
    const description = event.getDescription() || "";
    const marker = description.indexOf("Managed by FlowState") >= 0;
    return {
      uid: event.getId(),
      googleId: event.getId(),
      title: event.getTitle(),
      due: event.getStartTime().toISOString(),
      end: event.getEndTime().toISOString(),
      body: description,
      type: "event",
      cat: "personal",
      calendar: calendar.getName(),
      updated: event.getLastUpdated().getTime(),
      recurring: event.isRecurringEvent(),
      source: marker ? "flowstate" : "google"
    };
  });
}

function getFlowStateSheet_() {
  const props = PropertiesService.getScriptProperties();
  let spreadsheetId = props.getProperty(SPREADSHEET_PROPERTY);
  let spreadsheet = null;
  if (spreadsheetId) {
    try { spreadsheet = SpreadsheetApp.openById(spreadsheetId); } catch (error) {}
  }
  if (!spreadsheet) {
    spreadsheet = SpreadsheetApp.create("FlowState Google Sync");
    props.setProperty(SPREADSHEET_PROPERTY, spreadsheet.getId());
  }
  let sheet = spreadsheet.getSheetByName(SHEET_NAME);
  if (!sheet) {
    sheet = spreadsheet.getSheets()[0];
    sheet.setName(SHEET_NAME);
  }
  if (sheet.getLastRow() === 0) {
    sheet.appendRow(["Item ID", "Item JSON", "Calendar Event ID", "Sent Reminders"]);
    sheet.setFrozenRows(1);
  }
  return sheet;
}

function findFlowStateRow_(sheet, id) {
  const last = sheet.getLastRow();
  if (last < 2) return -1;
  const ids = sheet.getRange(2, 1, last - 1, 1).getValues();
  for (let i = 0; i < ids.length; i++) if (String(ids[i][0]) === String(id)) return i + 2;
  return -1;
}

function saveFlowStateItem_(item, calendarName) {
  const sheet = getFlowStateSheet_();
  const row = findFlowStateRow_(sheet, item.id);
  let oldEventId = "";
  let oldItem = null;
  let sent = {};
  if (row !== -1) {
    const values = sheet.getRange(row, 2, 1, 3).getValues()[0];
    try { oldItem = JSON.parse(values[0]); } catch (e) {}
    oldEventId = values[1] || "";
    try { sent = JSON.parse(values[2] || "{}"); } catch (e) {}
  }
  if (!oldItem || oldItem.due !== item.due ||
      JSON.stringify(oldItem.reminders || []) !== JSON.stringify(item.reminders || [])) sent = {};

  const calendar = resolveCalendar_(calendarName || item.calendar);
  let eventId = oldEventId || item.googleId || item.uid || "";
  const due = item.due ? new Date(item.due) : null;
  const validDue = due && !isNaN(due.getTime());
  if (item.done || !validDue) {
    if (eventId) {
      try { calendar.getEventById(eventId)?.deleteEvent(); } catch (e) {}
    }
    eventId = "";
  } else {
    let event = null;
    if (eventId) { try { event = calendar.getEventById(eventId); } catch (e) {} }
    const end = item.end ? new Date(item.end) : new Date(due.getTime() + 60 * 60 * 1000);
    const safeEnd = end > due ? end : new Date(due.getTime() + 60 * 60 * 1000);
    const title = item.title || "FlowState Reminder";
    const description = [item.body || "", item.cat ? "Category: " + item.cat : "", "Managed by FlowState"].filter(Boolean).join("\n\n");
    if (event) {
      event.setTitle(title); event.setTime(due, safeEnd); event.setDescription(description);
    } else {
      event = calendar.createEvent(title, due, safeEnd, { description: description });
      eventId = event.getId();
    }
  }
  const values = [item.id, JSON.stringify(item), eventId, JSON.stringify(sent)];
  if (row === -1) sheet.appendRow(values); else sheet.getRange(row, 1, 1, 4).setValues([values]);
}

function deleteFlowStateItem_(id, calendarName) {
  const sheet = getFlowStateSheet_();
  const row = findFlowStateRow_(sheet, id);
  if (row === -1) return;
  const eventId = sheet.getRange(row, 3).getValue();
  if (eventId) {
    try { resolveCalendar_(calendarName).getEventById(eventId)?.deleteEvent(); } catch (e) {}
  }
  sheet.deleteRow(row);
}

function checkFlowStateReminders() {
  const lock = LockService.getScriptLock();
  if (!lock.tryLock(1000)) return;
  try {
    const sheet = getFlowStateSheet_();
    const last = sheet.getLastRow();
    if (last < 2) return;
    const rows = sheet.getRange(2, 1, last - 1, 4).getValues();
    const now = new Date();
    rows.forEach((row, index) => {
      let item, sent = {};
      try { item = JSON.parse(row[1]); } catch (e) { return; }
      try { sent = JSON.parse(row[3] || "{}"); } catch (e) {}
      if (!item || item.done || !item.due) return;
      const due = new Date(item.due);
      if (isNaN(due.getTime())) return;
      (Array.isArray(item.reminders) ? item.reminders : []).forEach(minutes => {
        const mins = Number(minutes);
        if (!Number.isFinite(mins) || mins <= 0) return;
        const reminderTime = new Date(due.getTime() - mins * 60000);
        const key = String(mins) + "_" + due.getTime();
        if (now >= reminderTime && now <= due && !sent[key]) {
          MailApp.sendEmail(FLOWSTATE_EMAIL,
            "FlowState reminder: " + (item.title || "Upcoming item"),
            ["This is a reminder from FlowState.", "", item.title || "Upcoming item", "",
              "Due: " + due.toLocaleString(), "Reminder: " + mins + " minutes before", "", item.body || ""].join("\n"));
          sent[key] = true;
        }
      });
      sheet.getRange(index + 2, 4).setValue(JSON.stringify(sent));
    });
  } catch (error) { console.error(error); }
  finally { lock.releaseLock(); }
}

function testFlowStateConnection() {
  const calendar = CalendarApp.getDefaultCalendar();
  const start = new Date(Date.now() + 15 * 60 * 1000);
  const event = calendar.createEvent("FlowState temporary connection test", start, new Date(start.getTime() + 30 * 60 * 1000));
  MailApp.sendEmail(FLOWSTATE_EMAIL, "FlowState Calendar test",
    "A temporary test event was created in your Google Calendar and then removed.");
  event.deleteEvent();
  Logger.log("Calendar and Gmail test completed.");
}

function output(data) {
  return ContentService.createTextOutput(JSON.stringify(data)).setMimeType(ContentService.MimeType.JSON);
}
