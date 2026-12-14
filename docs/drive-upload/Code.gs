/**
 * PULSE daily CSV upload. Runs as the Google account that deploys it
 * and writes into a Drive folder that account owns.
 *
 * Deploy
 * 1. Open https://script.google.com while signed in as the account that should own the files.
 * 2. New project. Replace the default file with this script. Save.
 * 3. Project Settings → Script properties → add PULSE_TOKEN.
 *    Value: 32 or more random characters from a password manager.
 *    Do not put that string in the app repo or in git.
 *    Optional: PULSE_FOLDER_ID, the id of a folder you already own.
 *    If you leave it unset, the script uses a folder named PULSE that you own, or creates one.
 * 4. Deploy → New deployment → gear → Web app.
 *    Execute as: Me
 *    Who has access: Anyone
 *    Deploy, authorize, and copy the Web app URL (it ends in /exec).
 * 5. On the phone: Settings → Google Drive. Paste the URL and the token.
 *    The phone does not choose the folder. Leave Upload on and tap Test connection.
 * 6. After you change this script or the token: Deploy → Manage deployments →
 *    Edit → Version: New version → Deploy. Update the token on the phone if it changed.
 *
 * "Anyone" means the URL is not a Google login. The token is what rejects other callers.
 * The script runs as you, so files land in your Drive.
 *
 * POST JSON: { "token", "name", "csv", "probe" }
 * The folder field is ignored. probe:true checks the token and does not write a file.
 * A file with the same name in the folder is updated. Extras with that name are trashed.
 * Eight failed tokens in 15 minutes are rejected until that window passes.
 */
var MAX_CHARS = 9000000;
var FOLDER_NAME = "PULSE";
var TOKEN_FAIL_KEY = "pulse_token_fail";
var TOKEN_FAIL_LIMIT = 8;
var TOKEN_FAIL_SECONDS = 900;

function doPost(e) {
  try {
    var body = JSON.parse((e && e.postData && e.postData.contents) || "{}");
    if (!tokenOk_(body.token)) return json_({ ok: false, error: "unauthorized" });
    if (body.probe === true) return json_({ ok: true });
    var name = String(body.name || "").trim();
    var csv = String(body.csv == null ? "" : body.csv);
    if (!nameOk_(name)) return json_({ ok: false, error: "bad name" });
    if (csv.length > MAX_CHARS) return json_({ ok: false, error: "too large" });
    var lock = LockService.getScriptLock();
    lock.waitLock(30000);
    try {
      var folder = driveFolder_();
      var matches = folder.getFilesByName(name);
      var file;
      var updated = false;
      if (matches.hasNext()) {
        file = matches.next();
        file.setContent(csv);
        updated = true;
        while (matches.hasNext()) matches.next().setTrashed(true);
      } else {
        file = folder.createFile(name, csv, MimeType.CSV);
      }
      return json_({ ok: true, id: file.getId(), updated: updated });
    } finally {
      lock.releaseLock();
    }
  } catch (err) {
    return json_({ ok: false, error: "failed" });
  }
}

function doGet() {
  return json_({ ok: true });
}

function tokenOk_(got) {
  var cache = CacheService.getScriptCache();
  var fails = Number(cache.get(TOKEN_FAIL_KEY) || "0");
  if (fails >= TOKEN_FAIL_LIMIT) return false;
  var want = PropertiesService.getScriptProperties().getProperty("PULSE_TOKEN") || "";
  var a = String(got || "");
  var b = String(want);
  if (!b || b.length < 32 || a.length !== b.length) {
    noteTokenFail_(cache, fails);
    return false;
  }
  var diff = 0;
  for (var i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  if (diff !== 0) {
    noteTokenFail_(cache, fails);
    return false;
  }
  cache.remove(TOKEN_FAIL_KEY);
  return true;
}

function noteTokenFail_(cache, fails) {
  cache.put(TOKEN_FAIL_KEY, String(fails + 1), TOKEN_FAIL_SECONDS);
}

function nameOk_(name) {
  return /^pulse-\d{4}-\d{2}-\d{2}\.csv$/.test(name);
}

/**
 * PULSE_FOLDER_ID when that folder still exists and you own it.
 * Otherwise the first folder named PULSE that you own, or a new one.
 * A folder shared by someone else is never used.
 */
function driveFolder_() {
  var props = PropertiesService.getScriptProperties();
  var savedId = props.getProperty("PULSE_FOLDER_ID");
  if (savedId) {
    try {
      var saved = DriveApp.getFolderById(savedId);
      if (!saved.isTrashed() && ownedByMe_(saved)) return saved;
    } catch (err) {}
  }
  var found = DriveApp.getFoldersByName(FOLDER_NAME);
  while (found.hasNext()) {
    var candidate = found.next();
    if (!candidate.isTrashed() && ownedByMe_(candidate)) {
      props.setProperty("PULSE_FOLDER_ID", candidate.getId());
      return candidate;
    }
  }
  var created = DriveApp.createFolder(FOLDER_NAME);
  props.setProperty("PULSE_FOLDER_ID", created.getId());
  return created;
}

function ownedByMe_(folder) {
  var me = Session.getEffectiveUser().getEmail();
  var owner = folder.getOwner();
  if (!me || !owner) return false;
  return owner.getEmail() === me;
}

function json_(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
