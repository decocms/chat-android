// node --test scripts/*.test.mjs   (CI runs it; no network, no credentials)
import { test } from "node:test";
import assert from "node:assert/strict";
import {
  carAppOn, carAppRefusal, codeFromRelease, fitNotes, generateNotes, latestMainCode, noteLine, parseArgs, parseBool, parseFrom, parseNotes,
  onlyHoldRefusal, onlyReviewRefusal, parseRollout, Play, plannedRelease, prTitlesFromLog, reviewQuery, tagForCode, trackReleases, NOTES_LIMIT,
} from "./play.mjs";

test("args", () => {
  assert.deepEqual(parseArgs(["promote", "--from", "main", "--dry-run", "--rollout=0.5"]),
    { _: ["promote"], from: "main", "dry-run": true, rollout: "0.5" });
});

test("rollout: default 0.1 on production, 1 elsewhere and on a first release; bounds", () => {
  assert.equal(parseRollout("", "production"), 0.1);
  assert.equal(parseRollout("", "production", { first: true }), 1);
  assert.equal(parseRollout(undefined, "internal"), 1);
  assert.equal(parseRollout("0.5", "production"), 0.5);
  assert.equal(parseRollout("20%", "production"), 0.2);
  assert.equal(parseRollout("1.0", "production"), 1);
  assert.throws(() => parseRollout("0", "production"));
  assert.throws(() => parseRollout("1.5", "production"));
  assert.throws(() => parseRollout("abc", "production"));
  assert.throws(() => parseRollout("0.1", "production", { first: true }), /first release/);
});

test("from: main, a versionCode, a tag", () => {
  assert.deepEqual(parseFrom("main"), { kind: "main" });
  assert.deepEqual(parseFrom(""), { kind: "main" });
  assert.deepEqual(parseFrom("197"), { kind: "code", code: 197 });
  assert.deepEqual(parseFrom("android-0.1.197-49"), { kind: "tag", tag: "android-0.1.197-49" });
});

test("versionCode of a release, tag of a versionCode, newest main build", () => {
  assert.equal(codeFromRelease("android-latest", "deco.chat Android 0.1.200 (versionCode 200), abc."), 200);
  assert.equal(codeFromRelease("android-0.1.197-49", ""), 197);
  assert.equal(codeFromRelease("v1.0.0", "no code here"), null);
  const tags = ["android-latest", "android-0.1.200-53", "android-0.1.197-49", "android-0.1.19-3", "v1.0.0"];
  assert.equal(tagForCode(tags, 197), "android-0.1.197-49");
  assert.equal(tagForCode(tags, 19), "android-0.1.19-3");
  assert.equal(tagForCode(tags, 1), null);
  assert.equal(latestMainCode(tags), 200);
  assert.equal(latestMainCode(["android-latest"]), null);
});

test("PR titles from merge commits, chores left out", () => {
  const log = [
    "Merge pull request #52 from decocms/fix/login\x1ffix(auth): keep the app awake while signing in\n\nmore\x1e",
    "Merge branch 'main' into x\x1fwhatever\x1e",
    "Merge pull request #50 from decocms/ci\x1fci: cache gradle\x1e",
    "Merge pull request #46 from decocms/ui\x1fPhone layout for the room (#46)\x1e",
  ].join("\n");
  const titles = prTitlesFromLog(log);
  assert.deepEqual(titles, ["fix(auth): keep the app awake while signing in", "ci: cache gradle", "Phone layout for the room (#46)"]);
  assert.deepEqual(titles.map(noteLine), ["Keep the app awake while signing in", null, "Phone layout for the room"]);
});

test("notes stay within Play's 500 characters, with a … when cut", () => {
  const lines = Array.from({ length: 40 }, (_, i) => `Change number ${i} with a reasonably long description`);
  const text = fitNotes("What's new:", lines);
  assert.ok([...text].length <= NOTES_LIMIT, `${[...text].length}`);
  assert.ok(text.endsWith("• …"));
  assert.equal(fitNotes("H:", ["a", "b"]), "H:\n• a\n• b");
  const huge = fitNotes("H:", ["x".repeat(900)]);
  assert.ok([...huge].length <= NOTES_LIMIT);
});

test("generated notes: first release, PR list, nothing worth listing", () => {
  const first = generateNotes([], { first: true });
  assert.match(first["pt-BR"], /Primeira versão/);
  assert.match(first["en-US"], /first release/);
  const some = generateNotes(["feat(call): blur the background", "chore: bump"]);
  assert.equal(some["en-US"], "What's new:\n• Blur the background");
  assert.equal(some["pt-BR"], "Correções e melhorias:\n• Blur the background");
  assert.match(generateNotes(["chore: bump"])["en-US"], /Bug fixes/);
});

test("given notes: one text for both languages, or per language; too long is refused", () => {
  assert.deepEqual(parseNotes("Fixes"), { "pt-BR": "Fixes", "en-US": "Fixes" });
  assert.deepEqual(parseNotes("pt-BR: Correções en-US: Fixes"), { "pt-BR": "Correções", "en-US": "Fixes" });
  assert.deepEqual(parseNotes("en-US: a\\nb\npt-BR: c"), { "en-US": "a\nb", "pt-BR": "c" });
  assert.equal(parseNotes(""), null);
  assert.throws(() => parseNotes("x".repeat(501)), /500/);
});

test("promote: completed at 1.0, staged below; notes as Play wants them", () => {
  assert.deepEqual(plannedRelease({ action: "promote", code: 200, rollout: 1, name: "0.1.200 (200)" }),
    { name: "0.1.200 (200)", versionCodes: ["200"], status: "completed" });
  assert.deepEqual(plannedRelease({ action: "promote", code: 200, rollout: 0.1, notes: { "en-US": "x" } }),
    { name: "200", versionCodes: ["200"], status: "inProgress", userFraction: 0.1, releaseNotes: [{ language: "en-US", text: "x" }] });
});

test("halt, resume, complete change the staged release only", () => {
  const track = { releases: [
    { versionCodes: ["190"], status: "completed" },
    { versionCodes: ["200"], status: "inProgress", userFraction: 0.1, name: "n" },
  ] };
  assert.deepEqual(plannedRelease({ action: "halt", track }), { versionCodes: ["200"], status: "halted", userFraction: 0.1, name: "n" });
  assert.throws(() => plannedRelease({ action: "resume", track }), /no halted release/);
  assert.deepEqual(plannedRelease({ action: "complete", track }), { versionCodes: ["200"], status: "completed", name: "n" });
  assert.throws(() => plannedRelease({ action: "halt", track, code: 190 }), /versionCode 190/);
  const halted = { releases: [{ versionCodes: ["200"], status: "halted", userFraction: 0.1 }] };
  assert.deepEqual(plannedRelease({ action: "resume", track: halted, rollout: 0.5 }), { versionCodes: ["200"], status: "inProgress", userFraction: 0.5 });
  assert.deepEqual(plannedRelease({ action: "resume", track: halted, rollout: null }), { versionCodes: ["200"], status: "inProgress", userFraction: 0.1 });
  assert.deepEqual(plannedRelease({ action: "resume", track: halted, rollout: 1 }), { versionCodes: ["200"], status: "completed" });
  assert.throws(() => plannedRelease({ action: "complete", track: { releases: [] } }), /no inProgress\/halted/);
  assert.throws(() => plannedRelease({ action: "nope", track }), /unknown action/);
});

test("a staged release keeps the track's completed one; a completed release replaces it", () => {
  const track = { releases: [
    { versionCodes: ["190"], status: "completed", name: "old" },
    { versionCodes: ["195"], status: "halted", userFraction: 0.2 },
    { status: "draft", name: "draft" },
  ] };
  const staged = { versionCodes: ["200"], status: "inProgress", userFraction: 0.1 };
  assert.deepEqual(trackReleases(track, staged), [track.releases[0], staged]);
  const halted = { versionCodes: ["200"], status: "halted", userFraction: 0.1 };
  assert.deepEqual(trackReleases(track, halted), [track.releases[0], halted]);
  const done = { versionCodes: ["200"], status: "completed" };
  assert.deepEqual(trackReleases(track, done), [done]);
  // The same build, completed before, now staged: it is not kept twice.
  assert.deepEqual(trackReleases({ releases: [{ versionCodes: ["200"], status: "completed" }] }, staged), [staged]);
  assert.deepEqual(trackReleases(undefined, staged), [staged]);
});

test("car app: decoCarApp=true builds stay off beta and production", () => {
  assert.equal(carAppOn("org.gradle.caching=true\ndecoCarApp=true\n"), true);
  assert.equal(carAppOn("decoCarApp = true"), true);
  assert.equal(carAppOn("decoCarApp=false"), false);
  assert.equal(carAppOn("# decoCarApp=true"), false);
  assert.equal(carAppOn(""), false);
  const on = "decoCarApp=true";
  assert.equal(carAppRefusal("internal", on), null);
  assert.equal(carAppRefusal("alpha", on), null);
  assert.match(carAppRefusal("production", on, "versionCode 300"), /versionCode 300 .*decoCarApp=true/);
  assert.match(carAppRefusal("beta", on), /rejected/);
  // A build from before the flag (no line) or with it off may go anywhere.
  assert.equal(carAppRefusal("production", "org.gradle.caching=true"), null);
  assert.equal(carAppRefusal("production", "decoCarApp=false"), null);
  // Unknown commit: refused where it matters, fine on testing tracks.
  assert.match(carAppRefusal("production", null), /cannot tell/);
  assert.equal(carAppRefusal("alpha", null), null);
});

test("changes not sent for review: the option and the validate/commit query", () => {
  assert.equal(parseBool(undefined), false);
  assert.equal(parseBool("", true), true);
  assert.equal(parseBool(true), true);
  assert.equal(parseBool("true"), true);
  assert.equal(parseBool("false", true), false);
  assert.throws(() => parseBool("maybe"));
  assert.equal(parseArgs(["publish", "--changes-not-sent-for-review"])["changes-not-sent-for-review"], true);
  assert.equal(parseArgs(["publish", "--changes-not-sent-for-review", "false"])["changes-not-sent-for-review"], "false");
  assert.equal(reviewQuery(true), "?changesNotSentForReview=true");
  assert.equal(reviewQuery(false), "");
  assert.equal(onlyReviewRefusal("POST x:validate: HTTP 400: Changes cannot be sent for review automatically. Please set the query parameter changesNotSentForReview to true."), true);
  assert.equal(onlyReviewRefusal("POST x:validate: HTTP 400: Release in track targeting no countries"), false);
});

const REJECTED = "HTTP 400: Changes cannot be sent for review automatically. Please set the query parameter changesNotSentForReview to true.";
const AUTOMATIC = "HTTP 400: Changes are sent for review automatically. The query parameter changesNotSentForReview must not be set.";

/** A Play whose API answers `refuse(step)`: a message to fail with, or nothing. `steps` is what was called. */
function fakePlay(notSentForReview, refuse) {
  const play = new Play("token");
  const steps = [];
  play.edit = "1";
  play.notSentForReview = notSentForReview;
  play.call = async (_method, url) => {
    const step = url.replace(/^.*edits\/1:?/, "");
    steps.push(step);
    const message = refuse(step);
    if (message) throw new Error(message);
    return {};
  };
  return { play, steps };
}

test("sent by default; held when Play says an update is rejected, at validate or at commit", async () => {
  const ok = fakePlay(false, () => null);
  await ok.play.finish(false);
  assert.deepEqual(ok.steps, ["validate", "commit"]);
  assert.equal(ok.play.notSentForReview, false);

  const atValidate = fakePlay(false, (s) => (s === "validate" ? REJECTED : null));
  await atValidate.play.finish(false);
  assert.deepEqual(atValidate.steps, ["validate", "commit?changesNotSentForReview=true"]);
  assert.equal(atValidate.play.notSentForReview, true);

  const atCommit = fakePlay(false, (s) => (s === "commit" ? REJECTED : null));
  await atCommit.play.finish(false);
  assert.deepEqual(atCommit.steps, ["validate", "commit", "commit?changesNotSentForReview=true"]);
  assert.equal(atCommit.play.notSentForReview, true);
});

test("told to hold and Play only sends by itself: fails, never sends; other refusals fail too", async () => {
  assert.equal(onlyHoldRefusal(AUTOMATIC), true);
  assert.equal(onlyHoldRefusal(REJECTED), false);
  const held = fakePlay(true, (s) => (s.startsWith("commit") ? AUTOMATIC : null));
  await assert.rejects(held.play.finish(false), /--changes-not-sent-for-review false/);
  assert.deepEqual(held.steps, ["validate", "commit?changesNotSentForReview=true"]);

  const other = fakePlay(false, (s) => (s === "commit" ? "HTTP 400: Release in track targeting no countries" : null));
  await assert.rejects(other.play.finish(false), /no countries/);
  assert.deepEqual(other.steps, ["validate", "commit"]);
});
