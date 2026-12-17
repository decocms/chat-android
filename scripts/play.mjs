#!/usr/bin/env node
// Google Play for cx.deco.android over the Android Publisher API v3. Node stdlib only.
//
//   node scripts/play.mjs tracks
//       Every track and its releases (read-only).
//   node scripts/play.mjs publish --aab F --version-code N --tracks internal,alpha
//                                 [--mapping F] [--status completed|draft] [--name S] [--dry-run]
//                                 [--changes-not-sent-for-review [true|false]]
//       release.yml: uploads the AAB once (skipped when Play already has that versionCode, so a
//       re-run works) + mapping.txt, and puts that versionCode on every listed track, in one edit.
//   node scripts/play.mjs promote --from main|<release tag>|<versionCode> --to production
//                                 [--rollout 0.1] [--action promote|halt|resume|complete]
//                                 [--notes TEXT] [--dry-run] [--changes-not-sent-for-review [true|false]]
//       promote.yml: assigns a versionCode Play already has to a track. Never uploads.
//
// Credentials: PLAY_SERVICE_ACCOUNT_JSON (the key's JSON) or PLAY_SERVICE_ACCOUNT_FILE (a path).
// --dry-run builds the edit, runs edits:validate and deletes the edit: nothing reaches Play.
// --changes-not-sent-for-review: commit with changesNotSentForReview=true (edits:validate takes no such
// parameter, and its only complaint then, "Changes cannot be sent for review automatically", is let
// through; commit validates again). Play requires it while an update was rejected: the edit is
// committed, and someone sends it for review in Play Console › Publishing overview. Without the option,
// that refusal makes the script commit this way by itself. With it, and no rejected update, Play refuses
// the parameter ("must not be set"): the run fails and says so, as it never sends what it was told to hold.
// What changed is printed and appended to $GITHUB_STEP_SUMMARY when set.

import { createSign } from "node:crypto";
import { execFileSync } from "node:child_process";
import { appendFileSync, readFileSync } from "node:fs";
import { pathToFileURL } from "node:url";

const PACKAGE = process.env.PLAY_PACKAGE || "cx.deco.android";
const API = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${PACKAGE}`;
const UPLOAD = `https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/${PACKAGE}`;
export const TRACKS = ["internal", "alpha", "beta", "production"];
export const NOTES_LIMIT = 500; // Play's limit per language
export const NOTE_LANGS = ["pt-BR", "en-US"];

// ---------- pure parts (scripts/play.test.mjs) ----------

export function parseArgs(argv) {
  const out = { _: [] };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (!a.startsWith("--")) { out._.push(a); continue; }
    const eq = a.indexOf("=");
    if (eq > 0) { out[a.slice(2, eq)] = a.slice(eq + 1); continue; }
    const next = argv[i + 1];
    if (next === undefined || next.startsWith("--")) out[a.slice(2)] = true;
    else { out[a.slice(2)] = next; i++; }
  }
  return out;
}

/** A yes/no option: absent = `fallback`; a bare flag or true/1/yes = true; false/0/no = false. */
export function parseBool(value, fallback = false) {
  if (value === undefined || value === "") return fallback;
  if (value === true) return true;
  const v = String(value).trim().toLowerCase();
  if (["true", "1", "yes"].includes(v)) return true;
  if (["false", "0", "no"].includes(v)) return false;
  throw new Error(`expected true or false (got '${value}')`);
}

/** The query edits:commit takes: changesNotSentForReview=true, or nothing (edits:validate has no such parameter). */
export function reviewQuery(notSentForReview) {
  return notSentForReview ? "?changesNotSentForReview=true" : "";
}

/** edits:validate's answer when Play will not send changes for review by itself (an update was rejected). */
export function onlyReviewRefusal(message) {
  return /cannot be sent for review automatically/i.test(String(message || ""));
}

/** edits:commit's answer to changesNotSentForReview=true when no update is rejected: it only sends by itself. */
export function onlyHoldRefusal(message) {
  return /changesNotSentForReview must not be set/i.test(String(message || ""));
}

/**
 * "" = the default: 0.1 on production, 1 elsewhere, and 1 for a track's first release (Play:
 * "The first release on a track cannot be staged"). Returns a number in (0, 1].
 */
export function parseRollout(value, track, { first = false } = {}) {
  if (value === undefined || value === "" || value === true) return track === "production" && !first ? 0.1 : 1;
  const n = Number(String(value).replace("%", "")) / (String(value).endsWith("%") ? 100 : 1);
  if (!(n > 0 && n <= 1)) throw new Error(`rollout must be a fraction in (0, 1], e.g. 0.1 or 1.0 (got '${value}')`);
  if (first && n < 1) throw new Error(`the first release on ${track} cannot be staged (a Play rule): use rollout=1.0`);
  return n;
}

/** What `from` names: { kind: "main" } | { kind: "code", code } | { kind: "tag", tag }. */
export function parseFrom(from) {
  const f = String(from || "main").trim();
  if (f === "" || f === "main") return { kind: "main" };
  if (/^\d+$/.test(f)) return { kind: "code", code: Number(f) };
  return { kind: "tag", tag: f };
}

/** versionCode from a release tag or its notes ("... (versionCode 197) ..."). */
export function codeFromRelease(tag, body = "") {
  const m = /versionCode (\d+)/.exec(body || "");
  if (m) return Number(m[1]);
  const t = /^android-\d+\.\d+\.(\d+)-\d+$/.exec(tag);
  return t ? Number(t[1]) : null;
}

/** The release tag of a main build with this versionCode: android-0.1.<code>-<run>. */
export function tagForCode(tags, code) {
  const re = new RegExp(`^android-\\d+\\.\\d+\\.${code}-\\d+$`);
  return tags.find((t) => re.test(t)) || null;
}

/** The highest versionCode of a main build among release tags (android-latest is skipped). */
export function latestMainCode(tags) {
  let best = null;
  for (const t of tags) {
    const m = /^android-\d+\.\d+\.(\d+)-\d+$/.exec(t);
    if (m && (best === null || Number(m[1]) > best)) best = Number(m[1]);
  }
  return best;
}

/** Every versionCode a track's releases name. */
export function trackCodes(track) {
  return (track?.releases || []).flatMap((r) => (r.versionCodes || []).map(Number));
}

/** "fix(auth): keep the app awake" -> "Keep the app awake"; null for chores nobody wants to read. */
export function noteLine(title) {
  const t = String(title || "").trim();
  if (!t) return null;
  const m = /^(\w+)(\([^)]*\))?!?:\s*(.+)$/.exec(t);
  if (m && /^(chore|ci|docs?|test|tests|build|style|refactor|release)$/i.test(m[1])) return null;
  const text = (m ? m[3] : t).replace(/\s*\(#\d+\)$/, "").trim();
  return text ? text[0].toUpperCase() + text.slice(1) : null;
}

/** Bullets under a heading, cut to Play's 500 characters (counted as Play does: code points). */
export function fitNotes(heading, lines, limit = NOTES_LIMIT) {
  const len = (s) => [...s].length;
  let text = heading;
  let used = 0;
  for (const l of lines) {
    const next = `${text}\n• ${l}`;
    const left = lines.length - used - 1;
    // Leave room for "\n• …" while more lines may follow.
    if (len(next) + (left > 0 ? 3 : 0) > limit) break;
    text = next;
    used++;
  }
  if (used < lines.length && len(text) + 3 <= limit) text += "\n• …";
  if (used === 0 && lines.length) {
    // Not even one line fits under the heading: cut that line.
    const room = limit - len(heading) - 4;
    text = `${heading}\n• ${[...lines[0]].slice(0, Math.max(0, room)).join("")}…`;
  }
  return text;
}

/** Release notes from merged PR titles; `first` = no earlier production release. */
export function generateNotes(prTitles, { first = false } = {}) {
  if (first) {
    return {
      "pt-BR": "Primeira versão do deco.chat para Android: suas salas, conversas, agentes e chamadas no celular.",
      "en-US": "The first release of deco.chat for Android: your rooms, chats, agents and calls on the phone.",
    };
  }
  const lines = [...new Set(prTitles.map(noteLine).filter(Boolean))];
  if (!lines.length) {
    return { "pt-BR": "Correções e melhorias de estabilidade.", "en-US": "Bug fixes and stability improvements." };
  }
  return { "pt-BR": fitNotes("Correções e melhorias:", lines), "en-US": fitNotes("What's new:", lines) };
}

/** --notes: "pt-BR: … en-US: …" (either order, on one line or several) or one text for both. */
export function parseNotes(text) {
  const t = String(text || "").trim();
  if (!t) return null;
  const re = /(?:^|\s)(pt-BR|en-US):\s*/g;
  const marks = [...t.matchAll(re)];
  const out = {};
  if (!marks.length) {
    for (const l of NOTE_LANGS) out[l] = t;
  } else {
    marks.forEach((m, i) => {
      const start = m.index + m[0].length;
      const end = i + 1 < marks.length ? marks[i + 1].index : t.length;
      out[m[1]] = t.slice(start, end).trim().replace(/\\n/g, "\n");
    });
  }
  for (const [lang, v] of Object.entries(out)) {
    if ([...v].length > NOTES_LIMIT) throw new Error(`release notes ${lang}: ${[...v].length} characters, Play allows ${NOTES_LIMIT}`);
  }
  return out;
}

/** PR titles from `git log --first-parent --merges --format=%s%x1f%b%x1e`. */
export function prTitlesFromLog(log) {
  const titles = [];
  for (const rec of String(log).split("\x1e")) {
    const [subject = "", body = ""] = rec.split("\x1f");
    if (!/^Merge pull request #\d+/.test(subject.trim())) continue;
    const title = body.trim().split("\n")[0].trim();
    if (title) titles.push(title);
  }
  return titles;
}

/** The release an action makes on a track (trackReleases adds what the track keeps). */
export function plannedRelease({ action, track, code, rollout, name, notes }) {
  const releases = track?.releases || [];
  const has = (r, c) => (r.versionCodes || []).map(Number).includes(c);
  const pick = (statuses) => {
    const r = releases.find((x) => statuses.includes(x.status) && (code == null || has(x, code)));
    if (!r) {
      const what = code == null ? "" : ` with versionCode ${code}`;
      throw new Error(`no ${statuses.join("/")} release${what} on this track to ${action}`);
    }
    return structuredClone(r);
  };
  if (action === "promote") {
    if (code == null) throw new Error("promote needs a versionCode");
    const r = { name: name || String(code), versionCodes: [String(code)] };
    if (rollout >= 1) r.status = "completed";
    else { r.status = "inProgress"; r.userFraction = rollout; }
    if (notes) r.releaseNotes = Object.entries(notes).map(([language, text]) => ({ language, text }));
    return r;
  }
  if (action === "halt") { const r = pick(["inProgress"]); r.status = "halted"; return r; }
  if (action === "resume") {
    const r = pick(["halted"]);
    r.status = "inProgress";
    if (rollout != null && rollout < 1) r.userFraction = rollout;
    if (rollout != null && rollout >= 1) { r.status = "completed"; delete r.userFraction; }
    return r;
  }
  if (action === "complete") { const r = pick(["inProgress", "halted"]); r.status = "completed"; delete r.userFraction; return r; }
  throw new Error(`unknown action '${action}' (promote | halt | resume | complete)`);
}

/**
 * The releases to send for a track whose `release` changes. A staged (or halted) release keeps
 * the track's completed release beside it, for the users outside the rollout; a completed one
 * replaces it (a track holds one completed release). Drafts and older staged releases go.
 */
export function trackReleases(track, release) {
  const codes = new Set((release.versionCodes || []).map(String));
  const staged = ["inProgress", "halted"].includes(release.status);
  const kept = staged
    ? (track?.releases || []).filter((r) => r.status === "completed"
      && !(r.versionCodes || []).some((c) => codes.has(String(c))))
    : [];
  return [...kept.map((r) => structuredClone(r)), release];
}

// ---------- Android Auto templated messaging (car.app) ----------
// Templated messaging is beta: Play takes a build that declares it on internal and closed testing (alpha)
// only, and rejects the whole submission on open testing (beta) or production. A build has it when
// gradle.properties says decoCarApp=true at its commit (app/build.gradle.kts merges src/car then).

/** Tracks a car-app build must never reach. */
export const CAR_APP_BLOCKED = ["beta", "production"];

/** decoCarApp=true in a gradle.properties text (missing or anything else = off). */
export function carAppOn(properties) {
  return /^\s*decoCarApp\s*=\s*true\s*$/m.test(String(properties || ""));
}

/**
 * Why a build cannot go to `track`, or null when it may. `properties` = its commit's gradle.properties
 * (null when the commit is unknown: refused on a blocked track, since nobody can say it is clean).
 */
export function carAppRefusal(track, properties, what = "this build") {
  if (!CAR_APP_BLOCKED.includes(track)) return null;
  if (properties == null) {
    return `cannot tell whether ${what} carries the Android Auto car app (no release tag or commit for it): refusing ${track}. `
      + "Promote a build whose GitHub release tag is in this repo.";
  }
  if (!carAppOn(properties)) return null;
  return `${what} carries the Android Auto templated messaging app (decoCarApp=true), which Play accepts only on `
    + `internal and closed testing: ${track} would be rejected. Merge decoCarApp=false in gradle.properties, `
    + `then promote that build (README › Android Auto).`;
}

export function describeRelease(r) {
  const pct = r.userFraction != null ? ` ${+(r.userFraction * 100).toFixed(2)}%` : "";
  return `${(r.versionCodes || []).join(",") || "-"} ${r.status}${pct}${r.name ? ` "${r.name}"` : ""}`;
}

export function describeTrack(track) {
  const rs = track?.releases || [];
  return rs.length ? rs.map(describeRelease).join("; ") : "(empty)";
}

// ---------- Play API ----------

function serviceAccount() {
  const raw = process.env.PLAY_SERVICE_ACCOUNT_JSON
    || (process.env.PLAY_SERVICE_ACCOUNT_FILE && readFileSync(process.env.PLAY_SERVICE_ACCOUNT_FILE, "utf8"));
  if (!raw) throw new Error("no credentials: set PLAY_SERVICE_ACCOUNT_JSON or PLAY_SERVICE_ACCOUNT_FILE");
  const key = JSON.parse(raw);
  if (!key.client_email || !key.private_key) throw new Error("the service account JSON has no client_email/private_key");
  return key;
}

const b64u = (b) => Buffer.from(b).toString("base64url");

/** A key made seconds ago is refused ("Invalid JWT Signature") until Google has it everywhere. */
async function accessToken() {
  for (let attempt = 1; ; attempt++) {
    try { return await tokenOnce(); }
    catch (e) {
      if (attempt >= 4 || !/invalid_grant/.test(e.message)) throw e;
      await new Promise((r) => setTimeout(r, 5000));
    }
  }
}

async function tokenOnce() {
  const key = serviceAccount();
  const now = Math.floor(Date.now() / 1000);
  const head = b64u(JSON.stringify({ alg: "RS256", typ: "JWT", kid: key.private_key_id }));
  const claims = b64u(JSON.stringify({
    iss: key.client_email,
    scope: "https://www.googleapis.com/auth/androidpublisher",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  }));
  const sig = createSign("RSA-SHA256").update(`${head}.${claims}`).sign(key.private_key);
  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: `${head}.${claims}.${b64u(sig)}`,
    }),
    signal: AbortSignal.timeout(30_000),
  });
  const json = await res.json().catch(() => ({}));
  if (!res.ok || !json.access_token) throw new Error(`token: HTTP ${res.status} ${json.error || ""} ${json.error_description || ""}`);
  return json.access_token;
}

export class Play {
  constructor(token) { this.token = token; }

  async call(method, url, { body, file, timeout = 60_000 } = {}) {
    const headers = { Authorization: `Bearer ${this.token}` };
    let payload;
    if (file) { headers["Content-Type"] = "application/octet-stream"; payload = file; }
    else if (body !== undefined) { headers["Content-Type"] = "application/json"; payload = JSON.stringify(body); }
    for (let attempt = 1; ; attempt++) {
      const res = await fetch(url, { method, headers, body: payload, signal: AbortSignal.timeout(timeout) });
      const text = await res.text();
      if (res.ok) return text ? JSON.parse(text) : {};
      let msg = text.slice(0, 600);
      try { msg = JSON.parse(text).error?.message || msg; } catch {}
      if ((res.status >= 500 || res.status === 429) && attempt < 3) {
        console.log(`  ${method} ${url.replace(/^.*\/applications\//, "")}: HTTP ${res.status}, retrying`);
        await new Promise((r) => setTimeout(r, 3000 * attempt));
        continue;
      }
      const err = new Error(`${method} ${url.replace(/^.*\/applications\//, "")}: HTTP ${res.status}: ${msg}`);
      err.status = res.status;
      throw err;
    }
  }

  async open() { this.edit = (await this.call("POST", `${API}/edits`, { body: {} })).id; return this.edit; }
  e(path) { return `${API}/edits/${this.edit}${path}`; }
  async tracks() { return (await this.call("GET", this.e("/tracks"))).tracks || []; }
  async bundleCodes() { return ((await this.call("GET", this.e("/bundles"))).bundles || []).map((b) => Number(b.versionCode)); }
  async countries(track) {
    return ((await this.call("GET", this.e(`/countryAvailability/${track}`))).countries || []).map((c) => c.countryCode);
  }
  async listingLangs() { return ((await this.call("GET", this.e("/listings"))).listings || []).map((l) => l.language); }
  async setTrack(track, releases) { return this.call("PUT", this.e(`/tracks/${track}`), { body: { track, releases } }); }
  async uploadBundle(buf) {
    return this.call("POST", `${UPLOAD}/edits/${this.edit}/bundles?uploadType=media`, { file: buf, timeout: 15 * 60_000 });
  }
  async uploadMapping(code, buf) {
    return this.call("POST", `${UPLOAD}/edits/${this.edit}/apks/${code}/deobfuscationFiles/proguard?uploadType=media`,
      { file: buf, timeout: 10 * 60_000 });
  }
  async validate() { return this.call("POST", `${API}/edits/${this.edit}:validate`); }
  async commit() { return this.call("POST", `${API}/edits/${this.edit}:commit${reviewQuery(this.notSentForReview)}`); }
  async discard() {
    if (!this.edit) return;
    try { await this.call("DELETE", this.e("")); } catch (e) { console.log(`  (could not delete edit: ${e.message})`); }
    this.edit = null;
  }

  /** Play will not send the changes for review by itself: commit them held, for a person to send. */
  hold(step) {
    console.log(`${step}: Play will not send these changes for review by itself (an update was rejected); `
      + "committing with changesNotSentForReview=true");
    this.notSentForReview = true;
  }

  /** validate, then commit or (dry run) delete. */
  async finish(dryRun) {
    try {
      await this.validate();
      console.log("edits:validate passed");
    } catch (e) {
      if (!onlyReviewRefusal(e.message)) throw e;
      this.hold("edits:validate");
    }
    if (dryRun) { await this.discard(); console.log("dry run: edit deleted, nothing committed"); return; }
    try {
      await this.commit();
    } catch (e) {
      if (this.notSentForReview && onlyHoldRefusal(e.message)) {
        throw new Error(`${e.message} Play holds changes only while an update is rejected: run again with `
          + "--changes-not-sent-for-review false (promote.yml: untick changes_not_sent_for_review).");
      }
      if (this.notSentForReview || !onlyReviewRefusal(e.message)) throw e;
      this.hold("edits:commit");
      await this.commit();
    }
    this.edit = null;
    console.log("edit committed");
    if (this.notSentForReview) {
      console.log("::warning::changes not sent for review: send them in Play Console › Publishing overview › Send changes for review");
    }
  }
}

// ---------- git / GitHub (promote's `from` and release notes) ----------

function run(cmd, args) {
  try { return execFileSync(cmd, args, { encoding: "utf8", stdio: ["ignore", "pipe", "pipe"] }).trim(); }
  catch { return null; }
}

let releaseTagsCache;
function releaseTags() {
  if (releaseTagsCache === undefined) {
    const out = run("gh", ["release", "list", "--limit", "400", "--json", "tagName", "--jq", ".[].tagName"]);
    releaseTagsCache = out ? out.split("\n").filter(Boolean) : null;
  }
  return releaseTagsCache;
}

const commitOf = (tag) => tag && run("git", ["rev-parse", "--verify", "--quiet", `${tag}^{commit}`]);

function prTitlesBetween(fromSha, toSha) {
  const log = run("git", ["log", "--first-parent", "--merges", "--format=%s%x1f%b%x1e", `${fromSha}..${toSha}`]);
  return log == null ? null : prTitlesFromLog(log);
}

// ---------- commands ----------

function summary(md) {
  console.log(`\n${md}`);
  if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, `${md}\n`);
}

const notesMd = (notes) => Object.entries(notes || {})
  .map(([l, t]) => `- **${l}**: ${t.replace(/\n/g, " ")}`).join("\n");

async function cmdTracks(play) {
  await play.open();
  try {
    const tracks = await play.tracks();
    const lines = TRACKS.concat(tracks.map((t) => t.track).filter((t) => !TRACKS.includes(t)))
      .map((name) => `| ${name} | ${describeTrack(tracks.find((t) => t.track === name))} |`);
    summary(["### Google Play tracks (cx.deco.android)", "", "| track | releases |", "|---|---|", ...lines].join("\n"));
  } finally { await play.discard(); }
}

async function cmdPublish(play, a) {
  const tracks = String(a.tracks || "").split(",").map((s) => s.trim()).filter(Boolean);
  if (!tracks.length) throw new Error("--tracks is empty");
  for (const t of tracks) if (!TRACKS.includes(t)) throw new Error(`unknown track '${t}'`);
  const status = a.status || "completed";
  if (!["completed", "draft"].includes(status)) throw new Error(`--status must be completed or draft (got '${status}')`);
  if (!a.aab) throw new Error("--aab is required");
  const dryRun = !!a["dry-run"];
  let code = a["version-code"] ? Number(a["version-code"]) : null;

  await play.open();
  try {
    const before = await play.tracks();
    const known = await play.bundleCodes();
    let uploaded = false;
    if (code != null && known.includes(code)) {
      console.log(`versionCode ${code} is already in Play: no upload, only the tracks`);
    } else {
      console.log(`uploading ${a.aab}`);
      const res = await play.uploadBundle(readFileSync(a.aab));
      if (code != null && Number(res.versionCode) !== code) {
        throw new Error(`the AAB is versionCode ${res.versionCode}, expected ${code}`);
      }
      code = Number(res.versionCode);
      uploaded = true;
      console.log(`uploaded versionCode ${code}`);
    }
    if (a.mapping) {
      await play.uploadMapping(code, readFileSync(a.mapping));
      console.log(`mapping.txt attached to ${code}`);
    }
    // The car app (decoCarApp) never goes to beta/production, even if PLAY_TRACKS says so.
    let props = null;
    try { props = readFileSync("gradle.properties", "utf8"); } catch {}
    for (const t of tracks) {
      const why = carAppRefusal(t, props, `versionCode ${code}`);
      if (why) throw new Error(why);
    }
    const release = { name: a.name || String(code), versionCodes: [String(code)], status };
    for (const t of tracks) await play.setTrack(t, [release]);
    await play.finish(dryRun);

    const rows = tracks.map((t) => `| ${t} | ${describeTrack(before.find((x) => x.track === t))} | ${describeRelease(release)} |`);
    summary([
      `### Google Play: ${release.name} on ${tracks.join(" + ")}${dryRun ? " (dry run, not committed)" : ""}`
        + (play.notSentForReview ? " (changes not sent for review)" : ""),
      "",
      `versionCode ${code}: ${uploaded ? "uploaded" : "already in Play (not uploaded again)"}${a.mapping ? ", mapping.txt attached" : ""}.`,
      "",
      "| track | before | now |", "|---|---|---|", ...rows,
    ].join("\n"));
  } finally { await play.discard(); }
}

async function resolveFrom(from, tracks, bundles) {
  const f = parseFrom(from);
  if (f.kind === "code") return { code: f.code, tag: tagForCode(releaseTags() || [], f.code), how: "versionCode" };
  if (f.kind === "tag") {
    const json = run("gh", ["release", "view", f.tag, "--json", "tagName,body"]);
    if (!json) throw new Error(`no GitHub release '${f.tag}'`);
    const rel = JSON.parse(json);
    const code = codeFromRelease(rel.tagName, rel.body);
    if (code == null) throw new Error(`release '${f.tag}' names no versionCode`);
    // android-latest moves: name the build by its own tag.
    return { code, tag: tagForCode(releaseTags() || [], code) || f.tag, how: `release ${f.tag}` };
  }
  // main: the newest main build Play has. The newest android-* release, if its upload reached Play;
  // else the highest versionCode on internal/alpha.
  const tags = releaseTags() || [];
  const fromRelease = latestMainCode(tags);
  const onTesting = Math.max(-1, ...tracks.filter((t) => ["internal", "alpha"].includes(t.track)).flatMap(trackCodes));
  let code = null;
  let how;
  if (fromRelease != null && bundles.includes(fromRelease)) { code = fromRelease; how = "main (newest android-* release)"; }
  else if (onTesting >= 0) {
    code = onTesting;
    how = "main (highest on internal/alpha)";
    if (fromRelease != null) console.log(`::warning::newest release android-…${fromRelease} is not in Play; using ${code}`);
  }
  if (code == null) throw new Error("from=main: no main build found in Play");
  return { code, tag: tagForCode(tags, code), how };
}

async function notesFor({ code, tag, production }) {
  const prevCodes = trackCodes(production).filter((c) => c < code);
  if (!prevCodes.length) return { notes: generateNotes([], { first: true }), how: "first production release" };
  const prev = Math.max(...prevCodes);
  const tags = releaseTags() || [];
  const from = commitOf(tagForCode(tags, prev));
  const to = commitOf(tag);
  const titles = from && to ? prTitlesBetween(from, to) : null;
  if (titles == null) {
    console.log(`::warning::could not read the PRs between ${prev} and ${code} (tags/commits missing): generic notes`);
    return { notes: generateNotes([]), how: "generic" };
  }
  return { notes: generateNotes(titles), how: `${titles.length} PRs merged since ${prev}` };
}

async function cmdPromote(play, a) {
  const to = a.to || "production";
  if (!TRACKS.includes(to)) throw new Error(`--to must be one of ${TRACKS.join(", ")} (got '${to}')`);
  const action = a.action || "promote";
  const dryRun = !!a["dry-run"];
  const fromGiven = a.from && a.from !== "main";

  await play.open();
  try {
    const tracks = await play.tracks();
    const bundles = await play.bundleCodes();
    const target = tracks.find((t) => t.track === to) || { track: to, releases: [] };
    let code = null;
    let tag = null;
    let how = "";
    if (action === "promote" || fromGiven) ({ code, tag, how } = await resolveFrom(a.from, tracks, bundles));
    if (code != null && !bundles.includes(code)) {
      throw new Error(`versionCode ${code} is not among the app's bundles in Play (highest: ${Math.max(...bundles)}); promote never uploads`);
    }
    if (action === "promote") {
      // A build with the Android Auto car app (labs) stays on internal/alpha: Play rejects it elsewhere.
      const sha = commitOf(tag);
      const props = sha ? run("git", ["show", `${sha}:gradle.properties`]) ?? "" : null;
      const why = carAppRefusal(to, props, `versionCode ${code}${tag ? ` (${tag})` : ""}`);
      if (why) throw new Error(why);
    }
    // A track with no completed/staged release yet takes no staged rollout.
    const first = !(target.releases || []).some((r) => ["completed", "inProgress", "halted"].includes(r.status));
    const rollout = action === "promote" ? parseRollout(a.rollout, to, { first })
      : (a.rollout ? parseRollout(a.rollout, to) : null);
    if (action === "promote" && to !== "internal") {
      // Countries are set per track in Play Console only (the API reads them): say so plainly
      // instead of validate's "Release in track targeting no countries".
      const countries = await play.countries(to).catch(() => null);
      if (countries && !countries.length) {
        throw new Error(`${to} has no countries/regions in Play: someone with Play Console access sets them once (Play Console › ${to === "production" ? "Production" : "Testing › " + to} › Countries/regions)`);
      }
      if (countries) console.log(`${to} countries: ${countries.join(", ")}`);
    }

    let notes = null;
    let notesHow = "";
    let name = null;
    if (action === "promote") {
      // The name and notes the build already has on another track (or this one), if any.
      const same = tracks.flatMap((t) => t.releases || []).filter((r) => (r.versionCodes || []).map(Number).includes(code));
      name = (same.find((r) => r.name) || {}).name || null;
      notes = parseNotes(a.notes);
      notesHow = "given";
      const onTarget = (target.releases || []).find((r) => (r.versionCodes || []).map(Number).includes(code) && r.releaseNotes?.length);
      if (!notes && onTarget) {
        notes = Object.fromEntries(onTarget.releaseNotes.map((n) => [n.language, n.text]));
        notesHow = "kept from this track";
      }
      if (!notes) ({ notes, how: notesHow } = await notesFor({
        code, tag, production: tracks.find((t) => t.track === "production"),
      }));
      // Only the languages the store listing has: Play refuses notes in any other.
      const langs = await play.listingLangs().catch(() => []);
      if (langs.length) {
        const kept = Object.fromEntries(Object.entries(notes).filter(([l]) => langs.includes(l)));
        const dropped = Object.keys(notes).filter((l) => !langs.includes(l));
        if (dropped.length) console.log(`release notes: no store listing in ${dropped.join(", ")}, left out`);
        notes = Object.keys(kept).length ? kept : null;
      }
    }

    const release = plannedRelease({ action, track: target, code, rollout, name, notes });
    console.log(`${action} on ${to}: ${describeRelease(release)}${how ? ` (from ${how})` : ""}`);
    const releases = trackReleases(target, release);
    await play.setTrack(to, releases);
    await play.finish(dryRun);

    const verb = { promote: "promoted to", halt: "halted on", resume: "resumed on", complete: "completed on" }[action];
    summary([
      `### Google Play: ${release.versionCodes.join(",")} ${verb} ${to}${dryRun ? " (dry run: validated, not committed)" : ""}`
        + (play.notSentForReview ? " (changes not sent for review)" : ""),
      "",
      `| | ${to} |`, "|---|---|",
      `| before | ${describeTrack(target)} |`,
      `| ${dryRun ? "would be" : "now"} | ${releases.map(describeRelease).join("; ")} |`,
      "",
      how ? `\nFrom ${how}${tag ? `: \`${tag}\`` : ""}.` : "",
      notes ? `\nRelease notes (${notesHow}):\n\n${notesMd(notes)}` : "",
      "",
    ].join("\n"));
  } finally { await play.discard(); }
}

async function main() {
  const a = parseArgs(process.argv.slice(2));
  const cmd = a._[0];
  if (!["tracks", "publish", "promote"].includes(cmd)) {
    console.error("usage: play.mjs tracks | publish --aab F --tracks a,b [...] | promote --from main --to production [...]");
    process.exit(2);
  }
  const notSentForReview = parseBool(a["changes-not-sent-for-review"], false);
  const play = new Play(await accessToken());
  play.notSentForReview = notSentForReview;
  if (cmd === "tracks") await cmdTracks(play);
  if (cmd === "publish") await cmdPublish(play, a);
  if (cmd === "promote") await cmdPromote(play, a);
}

if (import.meta.url === pathToFileURL(process.argv[1] || "").href) {
  main().catch((e) => {
    console.error(`::error::${e.message}`);
    process.exit(1);
  });
}
