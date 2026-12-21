// Run from a clean AnimeShuffle checkout with dependencies installed, under Node 24.
// This is a client contract reference using the production app handler and synthetic data.
import { DatabaseSync } from "node:sqlite";
import { strict as assert } from "node:assert";
import { execFileSync } from "node:child_process";
import { randomBytes } from "node:crypto";
import { writeFileSync } from "node:fs";
import { resolve } from "node:path";
import { pathToFileURL } from "node:url";

const output = process.argv[2];
if (!output) throw new Error("Pass a new JSON filename. Existing files are protected.");
const { createCloudApp } = await import(pathToFileURL(resolve("cloudflare/app.mjs")).href);
const db = new DatabaseSync(":memory:");
const storage = {
  sql: {
    exec(query, ...args) {
      const statement = db.prepare(query);
      if (statement.columns().length) return statement.all(...args);
      statement.run(...args);
      return [];
    },
  },
  transactionSync(run) {
    db.exec("BEGIN");
    try {
      const result = run();
      db.exec("COMMIT");
      return result;
    } catch (error) {
      db.exec("ROLLBACK");
      throw error;
    }
  },
};
const origin = "https://shuffle.example";
const app = createCloudApp(storage, {
  PUBLIC_ORIGIN: origin,
  TOKEN_ENCRYPTION_KEY: randomBytes(32).toString("hex"),
  MAL_CLIENT_ID: "synthetic-example",
  DB_BACKGROUND_READ_LIMIT: "0",
}, {
  interval: 0,
  fetcher: async (input) => {
    const url = new URL(typeof input === "string" ? input : input.url ?? input.href);
    assert.equal(url.pathname, "/v2/anime/42");
    return Response.json({
      id: 42, title: "Example Series", media_type: "tv", num_episodes: 12,
      average_episode_duration: 1440, status: "finished_airing", nsfw: "white",
      genres: [{ id: 1, name: "Action" }], mean: 7.8,
    });
  },
});
const cases = [];
const credentials = { username: "ExampleViewer", password: randomBytes(24).toString("hex") };
function createClient(client) {
  let cookie = "";
  let csrf = "";
  return async function request(name, path, body, expectedStatus = 200, staleToken = false) {
    const method = body === undefined ? "GET" : "POST";
    const headers = { cookie, "cf-connecting-ip": "192.0.2.1" };
    if (method === "POST") {
      headers.origin = origin;
      headers["content-type"] = "application/json";
      headers["x-csrf-token"] = staleToken ? "invalid" : csrf;
    }
    const response = await app.fetch(new Request(origin + path, {
      method, headers, body: JSON.stringify(body),
    }));
    const data = await response.json();
    assert.equal(response.status, expectedStatus, name);
    const rotated = response.headers.has("set-cookie");
    if (rotated) cookie = response.headers.get("set-cookie").split(";")[0];
    if (data.csrf) csrf = data.csrf;
    const safe = structuredClone(data);
    if (safe.csrf) safe.csrf = "<session-csrf>";
    if (safe.account) safe.account.id = "local:synthetic-viewer";
    const requestBody = body?.password ? { ...body, password: "<synthetic-password>" } : body;
    cases.push({ client, name, method, path, requestBody, staleToken, status: response.status, rotated, response: safe });
    return data;
  };
}
try {
  const web = createClient("web");
  const android = createClient("android");
  await web("guest", "/api/session");
  await web("register", "/api/account/register", credentials);
  await android("second-guest", "/api/session");
  await android("login", "/api/account/login", credentials);
  const initial = await android("initial-state", "/api/account/state");
  const anime = await web("normalized-detail", "/api/anime/42");
  assert.equal(anime.id, 42);
  const reaction = { action: "watch", at: 1700000000000, anime };
  const save = { revision: initial.revision, changes: [{ id: 42, reaction }] };
  const saved = await web("web-saves-title", "/api/account/state", save);
  const staleEdit = { revision: initial.revision, changes: [], settings: { autoAdd: true } };
  const conflict = await android("stale-edit", "/api/account/state", staleEdit, 409);
  assert.equal(conflict.code, "sync_conflict");
  const current = await android("refresh-after-conflict", "/api/account/state");
  assert.equal(current.revision, saved.revision);
  assert.equal(current.reactions["42"].action, "watch");
  const updated = await android("rebase-settings", "/api/account/state", {
    ...staleEdit, revision: current.revision,
  });
  const merged = await web("web-sees-both", "/api/account/state");
  assert.equal(merged.settings.autoAdd, true);
  assert.equal(merged.reactions["42"].action, "watch");
  await android("stale-csrf", "/api/account/preferences", { preferences: {} }, 403, true);
  await android("unlinked-plan", "/api/plan", { id: 42 }, 401);
  await android("remove-site-save", "/api/account/state", {
    revision: updated.revision, changes: [{ id: 42, reaction: null }],
  });
  const after = await web("web-sees-removal", "/api/account/state");
  assert.deepEqual(Object.keys(after.reactions), []);
  await android("logout", "/api/logout", {});
  await android("signed-out-state", "/api/account/state", undefined, 401);
  const fixture = {
    schema: 1, source: execFileSync("git", ["rev-parse", "HEAD"], { encoding: "utf8" }).trim(), cases,
  };
  const text = JSON.stringify(fixture, null, 2);
  assert.equal(text.includes(credentials.password), false);
  writeFileSync(output, text + "\n", { flag: "wx" });
  console.log("Verified", cases.length, "synthetic HTTP cases across two simulated clients.");
} finally {
  db.close();
}
