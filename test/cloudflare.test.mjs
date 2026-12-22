import test from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import { createCloudApp } from "../cloudflare/app.mjs";
function storage() {
  const db = new DatabaseSync(":memory:");
  return {
    db,
    sql: {
      exec(query, ...args) {
        const statement = db.prepare(query);
        if (statement.columns().length) return statement.all(...args);
        statement.run(...args);
        return [];
      },
    },
    transactionSync(fn) {
      db.exec("BEGIN");
      try {
        const result = fn();
        db.exec("COMMIT");
        return result;
      } catch (error) {
        db.exec("ROLLBACK");
        throw error;
      }
    },
  };
}
const env = {
  PUBLIC_ORIGIN: "https://shuffle.example",
  TOKEN_ENCRYPTION_KEY: "ab".repeat(32),
  MAL_CLIENT_ID: "TEST",
  MAL_CLIENT_SECRET: "TEST_SECRET",
};
function browser(getApp, ip = "1.2.3.4") {
  let cookie = "",
    csrf = "";
  return {
    async request(path, data, extra = {}) {
      const response = await getApp().fetch(
        new Request(env.PUBLIC_ORIGIN + path, {
          method: data === undefined ? "GET" : "POST",
          headers: {
            cookie,
            "cf-connecting-ip": ip,
            ...(data === undefined
              ? {}
              : {
                  origin: env.PUBLIC_ORIGIN,
                  "content-type": "application/json",
                  "x-csrf-token": csrf,
                }),
            ...extra,
          },
          body: data === undefined ? undefined : JSON.stringify(data),
        }),
      );
      if (response.headers.get("set-cookie"))
        cookie = response.headers.get("set-cookie").split(";")[0];
      let body;
      try {
        body = await response.json();
      } catch {}
      if (body?.csrf) csrf = body.csrf;
      return { response, body };
    },
  };
}
const anime = {
  id: 42,
  title: "Test anime",
  genres: ["Action"],
  format: "tv",
  episodes: 12,
  duration: 24,
  status: "finished_airing",
  nsfw: "white",
};
test("database background budget pauses all enrichment queues without blocking anime metadata", async () => {
  const s = storage();
  const app = createCloudApp(
    s,
    { ...env, DB_BACKGROUND_READ_LIMIT: "0" },
    {
      interval: 0,
      fetcher: async () =>
        Response.json({
          id: 42,
          title: "Budget fixture",
          nsfw: "white",
          media_type: "tv",
          num_episodes: 12,
        }),
    },
  );
  const response = await app.fetch(
    new Request(env.PUBLIC_ORIGIN + "/api/anime/42"),
  );
  assert.equal(response.status, 200);
  assert.equal((await response.json()).title, "Budget fixture");
  for (const table of ["review_jobs", "episode_jobs", "model_catalog_jobs"])
    assert.equal(s.db.prepare(`SELECT COUNT(*) n FROM ${table}`).get().n, 0);
  assert.equal(app.rowUsage.diagnostics().backgroundPaused, true);
  s.db.close();
});
test("rated-title eligibility and cache expiry use indexes instead of full table scans", () => {
  const s = storage();
  createCloudApp(s, env, { interval: 0 });
  for (const table of ["reactions", "guest_reactions"]) {
    const plan = s.db
      .prepare(
        `EXPLAIN QUERY PLAN SELECT 1 FROM ${table} WHERE anime_id=? AND json_extract(value,'$.action') IN ('good','bad') LIMIT 1`,
      )
      .all(123);
    assert.ok(
      plan.some((r) => r.detail.includes(`USING INDEX ${table}_rated_anime`)),
      JSON.stringify(plan),
    );
    assert.ok(
      !plan.some((r) => r.detail.startsWith("SCAN ")),
      JSON.stringify(plan),
    );
  }
  const expiry = s.db
    .prepare("EXPLAIN QUERY PLAN DELETE FROM public_mal_cache WHERE expires<=?")
    .all(Date.now());
  assert.ok(expiry.some((r) => r.detail.includes("public_mal_cache_expiry")));
  s.db.close();
});
test("Cloudflare accounts and sessions survive restart; devices share preferences and per-anime changes", async () => {
  const db = storage();
  let app = createCloudApp(db, env, { interval: 0 });
  const a = browser(() => app),
    b = browser(() => app),
    other = browser(() => app);
  await a.request("/api/session");
  const registered = await a.request("/api/account/register", {
    username: "Viewer",
    password: "a secure testing password",
    preferences: { requiredThemes: ["Mecha"], favoriteGenres: ["Action"] },
    onboardingComplete: true,
  });
  assert.deepEqual(registered.body.preferences.requiredThemes, ["Mecha"]);
  assert.equal(registered.body.onboardingComplete, true);
  assert.equal(registered.response.status, 200);
  assert.equal(registered.body.cloudSync, true);
  assert.match(
    registered.response.headers.get("set-cookie"),
    /HttpOnly.*SameSite=Lax.*Secure/,
  );
  await a.request("/api/account/preferences", {
    preferences: { favoriteGenres: ["Action"] },
  });
  assert.equal(
    (
      await a.request("/api/account/state", {
        revision: 0,
        changes: [
          {
            id: 42,
            reaction: { anime, action: "watch", at: 123, reason: "characters" },
          },
        ],
      })
    ).response.status,
    200,
  );
  app = createCloudApp(db, env, { interval: 0 });
  assert.equal((await a.request("/api/session")).body.account.name, "Viewer");
  await b.request("/api/session");
  await b.request("/api/account/login", {
    username: "Viewer",
    password: "a secure testing password",
  });
  const shared = (await b.request("/api/account/state")).body;
  assert.equal(shared.reactions[42].action, "watch");
  assert.equal(shared.reactions[42].reason, "characters");
  assert.deepEqual(shared.preferences.favoriteGenres, ["Action"]);
  assert.equal(
    (await b.request("/api/account/state", { revision: 0, changes: [] }))
      .response.status,
    409,
  );
  assert.equal(
    (
      await b.request("/api/account/state", {
        revision: 1,
        changes: [{ id: 42, reaction: null }],
      })
    ).response.status,
    200,
  );
  assert.deepEqual((await a.request("/api/account/state")).body.reactions, {});
  const denied = await a.request(
    "/api/account/state",
    { revision: 2, changes: [] },
    { origin: "https://evil.example" },
  );
  assert.equal(denied.response.status, 403);
  await other.request("/api/session");
  await other.request("/api/account/register", {
    username: "Other",
    password: "a secure testing password",
  });
  assert.deepEqual(
    (await other.request("/api/account/state")).body.reactions,
    {},
  );
  assert.equal((await a.request("/api/logout", {})).response.status, 200);
  assert.equal((await a.request("/api/account/state")).response.status, 401);
  assert.equal(
    (await b.request("/api/account/state")).response.status,
    200,
    "logging out one device leaves the other authenticated",
  );
  db.db.close();
});
test("MAL identity and encrypted connection persist across devices and refreshed tokens survive restart", async () => {
  const db = storage();
  let tokens = 0;
  const fetcher = async (url) =>
    new Response(
      JSON.stringify(
        url.includes("/token")
          ? {
              access_token: "PRIVATE_ACCESS_" + ++tokens,
              refresh_token: "PRIVATE_REFRESH",
              expires_in: 1,
            }
          : { id: 7, name: "MALViewer" },
      ),
    );
  let app = createCloudApp(db, env, { fetcher, interval: 0 });
  const a = browser(() => app);
  await a.request("/api/session");
  const start = await a.request("/auth/start");
  const params = new URL(start.response.headers.get("location")).searchParams;
  const callback = await a.request(
    "/auth/callback?state=" + params.get("state") + "&code=TEST_CODE",
  );
  assert.equal(callback.response.status, 302);
  assert.equal((await a.request("/api/session")).body.account.id, "mal:7");
  assert.equal(
    (
      await a.request(
        "/auth/callback?state=" + params.get("state") + "&code=TEST_CODE",
      )
    ).response.headers.get("location"),
    "/?auth_error=state",
  );
  await a.request("/api/profile");
  assert.ok(tokens >= 2);
  const stored = db.db.prepare("SELECT tokens FROM accounts").get().tokens;
  assert.ok(!stored.includes("PRIVATE"));
  app = createCloudApp(db, env, { fetcher, interval: 0 });
  assert.equal((await a.request("/api/session")).body.connected, true);
  const b = browser(() => app);
  await b.request("/api/session");
  const second = await b.request("/auth/start");
  const state = new URL(
    second.response.headers.get("location"),
  ).searchParams.get("state");
  await b.request("/auth/callback?state=" + state + "&code=OTHER_CODE");
  assert.equal((await b.request("/api/session")).body.account.id, "mal:7");
  assert.equal(db.db.prepare("SELECT count(*) AS n FROM accounts").get().n, 1);
  db.db.close();
});

test("Android MAL sign-in reuses a linked website account and syncs reactions both ways", async () => {
  const db = storage();
  try {
    const app = createCloudApp(db, env, {
      interval: 0,
      fetcher: async (url) =>
        Response.json(
          url.includes("/token")
            ? {
                access_token: "PRIVATE",
                refresh_token: "PRIVATE",
                expires_in: 3600,
              }
            : { id: 77, name: "LinkedViewer" },
        ),
    });
    const desktop = browser(() => app),
      android = browser(() => app);
    await desktop.request("/api/session");
    const registered = await desktop.request("/api/account/register", {
      username: "LinkedViewer",
      password: "a secure testing password",
      preferences: { favoriteGenres: ["Action"] },
      onboardingComplete: true,
    });
    for (const device of [desktop, android]) {
      await device.request("/api/session");
      const start = await device.request("/auth/start");
      const state = new URL(
        start.response.headers.get("location"),
      ).searchParams.get("state");
      const callback = await device.request(
        `/auth/callback?state=${state}&code=FIXTURE`,
      );
      assert.equal(callback.response.headers.get("location"), "/?connected=1");
      assert.equal(
        (await device.request("/api/session")).body.account.id,
        registered.body.account.id,
      );
    }
    const before = (await desktop.request("/api/account/state")).body;
    await desktop.request("/api/account/state", {
      revision: before.revision,
      changes: [
        {
          id: 42,
          reaction: { anime, action: "watch", at: 123, reason: "characters" },
        },
      ],
    });
    const onPhone = (await android.request("/api/account/state")).body;
    assert.equal(onPhone.reactions[42].action, "watch");
    assert.equal(onPhone.reactions[42].reason, "characters");
    assert.deepEqual(onPhone.preferences.favoriteGenres, ["Action"]);
    await android.request("/api/account/state", {
      revision: onPhone.revision,
      changes: [{ id: 42, reaction: { anime, action: "good", at: 124 } }],
    });
    assert.equal(
      (await desktop.request("/api/account/state")).body.reactions[42].action,
      "good",
    );
    assert.equal(
      db.db.prepare("SELECT count(*) AS n FROM accounts").get().n,
      1,
    );
  } finally {
    db.db.close();
  }
});

test("MAL callback failures identify the failing stage without returning provider details", async () => {
  for (const failedStage of ["token", "profile"]) {
    const db = storage();
    const app = createCloudApp(db, env, {
      interval: 0,
      fetcher: async (url) => {
        if (url.includes("/token") && failedStage !== "token")
          return Response.json({
            access_token: "PRIVATE",
            refresh_token: "PRIVATE",
            expires_in: 3600,
          });
        return new Response("PRIVATE_PROVIDER_DETAILS", { status: 401 });
      },
    });
    const a = browser(() => app);
    const start = await a.request("/auth/start");
    const state = new URL(
      start.response.headers.get("location"),
    ).searchParams.get("state");
    const result = await a.request(
      "/auth/callback?state=" + state + "&code=FIXTURE",
    );
    assert.equal(
      result.response.headers.get("location"),
      "/?auth_error=" +
        (failedStage === "token" ? "token_rejected" : failedStage),
    );
    assert.equal((await a.request("/api/session")).body.account, null);
    db.db.close();
  }
});

test("public anime cache survives Worker restart and expires without caching user data", async () => {
  const db = storage();
  let calls = 0;
  const fetcher = async () => {
    calls++;
    return Response.json({ id: 42, title: "Cached anime", nsfw: "white" });
  };
  let app = createCloudApp(db, env, { interval: 0, fetcher });
  const viewer = browser(() => app);
  assert.equal(
    (await viewer.request("/api/anime/42")).body.title,
    "Cached anime",
  );
  app = createCloudApp(db, env, { interval: 0, fetcher });
  const cachedResult = await viewer.request("/api/anime/42", undefined, {
    "X-AnimeShuffle-Debug": "1",
  });
  assert.match(
    cachedResult.response.headers.get("Server-Timing"),
    /cache_hits;dur=1.0/,
  );
  assert.equal(calls, 1, "a new Worker instance reuses the public response");
  db.sql.exec("UPDATE public_mal_cache SET expires=0");
  app = createCloudApp(db, env, { interval: 0, fetcher });
  await viewer.request("/api/anime/42");
  assert.equal(calls, 2, "expired entries are fetched again");
  db.db.close();
});

test("catalog includes audience ratings and continues beyond the old 5000 offset cutoff", async () => {
  const db = storage();
  try {
    const app = createCloudApp(db, env, {
      interval: 0,
      fetcher: async (raw) => {
        const url = new URL(raw);
        assert.equal(url.pathname, "/v2/anime/ranking");
        assert.equal(url.searchParams.get("offset"), "5050");
        const fields = url.searchParams.get("fields").split(",");
        assert.ok(fields.includes("rating"));
        assert.ok(fields.includes("mean"));
        assert.ok(
          !fields.includes("related_anime"),
          "prequels are detail-only in MAL",
        );
        return Response.json({
          data: [
            {
              node: {
                id: 42,
                title: "All ages",
                rating: "g",
                mean: 7.5,
                nsfw: "white",
              },
            },
          ],
          paging: {
            next: "https://api.myanimelist.net/v2/anime/ranking?offset=5100",
          },
        });
      },
    });
    const result = await browser(() => app).request(
      "/api/catalog?source=popular&offset=5050",
    );
    assert.equal(result.response.status, 200);
    assert.equal(result.body.nextOffset, 5100);
    assert.equal(result.body.data[0].ageRating, "g");
    assert.equal(result.body.data[0].score, 7.5);
  } finally {
    db.db.close();
  }
});

for (const [pageSize, total] of [[100, 207], [500, 1207]])
test(`personal MAL list imports all ${total} plans with ${pageSize}-entry upstream pages`, async () => {
  const db = storage();
  try {
    const app = createCloudApp(db, env, {
      interval: 0,
      fetcher: async (raw) => {
        const url = new URL(raw);
        if (url.pathname.endsWith("/token"))
          return Response.json({
            access_token: "PRIVATE",
            refresh_token: "PRIVATE",
            expires_in: 3600,
          });
        if (url.pathname === "/v2/users/@me")
          return Response.json({ id: 42, name: "Viewer" });
        assert.equal(url.pathname, "/v2/users/@me/animelist");
        assert.equal(url.searchParams.get("limit"), "500");
        assert.equal(
          url.searchParams.get("nsfw"),
          "true",
          "personal lists must include every saved entry",
        );
        const offset = Number(url.searchParams.get("offset"));
        const data = Array.from(
          { length: Math.min(pageSize, total - offset) },
          (_, i) => ({
            node: {
              id: offset + i + 1,
              title: `Saved ${offset + i + 1}`,
              nsfw: offset + i < total - 18 ? "white" : "gray",
            },
            list_status: { status: "plan_to_watch" },
          }),
        );
        return Response.json({
          data,
          paging:
            offset + pageSize < total
              ? {
                  next: `https://api.myanimelist.net/v2/users/@me/animelist?offset=${offset + pageSize}`,
                }
              : {},
        });
      },
    });
    const client = browser(() => app);
    const start = await client.request("/auth/start");
    const state = new URL(
      start.response.headers.get("location"),
    ).searchParams.get("state");
    await client.request(`/auth/callback?state=${state}&code=FIXTURE`);
    const entries = [];
    let offset = 0;
    do {
      const result = await client.request(`/api/list?offset=${offset}`);
      assert.equal(result.response.status, 200);
      entries.push(...result.body.data);
      offset = result.body.nextOffset;
    } while (offset !== null);
    assert.equal(entries.length, total);
    assert.equal(new Set(entries.map((a) => a.id)).size, total);
    assert.equal(entries.filter((a) => a.nsfw === "gray").length, 18);
    const { combinedWatchlist } = await import("../src/lib/watchlist.js");
    assert.equal(combinedWatchlist({}, entries).length, total);
  } finally {
    db.db.close();
  }
});

test("catalog requests include NSFW only with an explicit opt-in query", async () => {
  const db = storage();
  const received = [];
  try {
    const app = createCloudApp(db, env, {
      interval: 0,
      fetcher: async (raw) => {
        received.push(new URL(raw).searchParams.get("nsfw"));
        return Response.json({ data: [], paging: {} });
      },
    });
    const client = browser(() => app);
    for (const query of ["", "&nsfw=true", "&nsfw=false"])
      assert.equal(
        (await client.request("/api/catalog?source=popular" + query)).response
          .status,
        200,
      );
    assert.deepEqual(received, ["false", "true"]); // The final safe request reuses only the safe cache.
  } finally {
    db.db.close();
  }
});

test("filtered candidate route caches Tenrai pages across Worker restarts", async () => {
  const db = storage();
  let calls = 0;
  const options = {
    interval: 0,
    fetcher: async (raw) => {
      calls++;
      const url = new URL(raw);
      assert.equal(url.hostname, "api.tenrai.org");
      assert.equal(url.searchParams.get("min_score"), "8");
      return Response.json({
        data: [
          {
            mal_id: 7,
            title: "Candidate",
            rating: "PG-13 - Teens 13 or older",
            type: "TV",
            score: 8.2,
          },
        ],
        pagination: { has_next_page: false },
      });
    },
  };
  try {
    const path =
      "/api/catalog?provider=tenrai&preferences=" +
      encodeURIComponent(JSON.stringify({ scoreMin: 8 }));
    let app = createCloudApp(db, env, options);
    let result = await browser(() => app).request(path);
    assert.equal(result.response.status, 200);
    assert.equal(result.body.data[0].id, 7);
    app = createCloudApp(db, env, options);
    result = await browser(() => app).request(path);
    assert.equal(result.body.cacheHit, true);
    assert.equal(calls, 1);
  } finally {
    db.db.close();
  }
});

test("recommendation events are authenticated, account scoped, idempotent and exported only to the owner", async () => {
  const db = storage();
  const app = createCloudApp(db, env, { interval: 0 });
  const a = browser(() => app),
    b = browser(() => app, "2.3.4.5");
  await a.request("/api/session");
  await b.request("/api/session");
  assert.equal(
    (await a.request("/api/recommendation-events", { events: [] })).response
      .status,
    401,
  );
  await a.request("/api/account/register", {
    username: "EventsOwner",
    password: "a secure testing password",
  });
  await b.request("/api/account/register", {
    username: "EventsOther",
    password: "another secure password",
  });
  const event = {
    eventId: "event-12345678",
    animeId: 42,
    kind: "impression",
    at: Date.now(),
    surface: "recommendations",
    position: 2,
    model: "hybrid-v1",
  };
  for (let i = 0; i < 2; i++)
    assert.equal(
      (
        await a.request("/api/recommendation-events", {
          events: [event],
          accountId: "EventsOther",
        })
      ).response.status,
      200,
    );
  assert.equal(
    (await a.request("/api/recommendation-events")).body.events.length,
    1,
  );
  assert.equal(
    (await b.request("/api/recommendation-events")).body.events.length,
    0,
  );
  assert.equal(
    (
      await a.request("/api/recommendation-events", {
        events: [{ ...event, eventId: "bad-12345678", kind: "arbitrary" }],
      })
    ).response.status,
    400,
  );
  assert.equal(
    (await a.request("/api/admin/recommendation-evaluation")).response.status,
    403,
  );
  const owner = db.db
    .prepare("SELECT id FROM accounts WHERE username=?")
    .get("EventsOwner").id;
  const ownerApp = createCloudApp(
    db,
    { ...env, ADMIN_ACCOUNT_IDS: owner },
    { interval: 0 },
  );
  const c = browser(() => ownerApp, "3.4.5.6");
  await c.request("/api/session");
  await c.request("/api/account/login", {
    username: "EventsOwner",
    password: "a secure testing password",
  });
  await c.request("/api/account/state", {
    revision: 0,
    changes: [{ id: 42, reaction: { anime, action: "good", at: Date.now() } }],
  });
  const exported = await c.request("/api/admin/recommendation-evaluation");
  assert.equal(exported.response.status, 200);
  assert.equal(exported.body.users[0].events.length, 1);
  assert.doesNotMatch(
    JSON.stringify(exported.body),
    /EventsOwner|EventsOther|password_hash|csrf/,
  );
});

test("optional feedback round trips through account sync with axis validation and note limits", async () => {
  const db = storage();
  try {
    const app = createCloudApp(db, env, { interval: 0 });
    const a = browser(() => app);
    await a.request("/api/session");
    await a.request("/api/account/register", {
      username: "FeedbackViewer",
      password: "testing feedback password",
    });
    const response = await a.request("/api/account/state", {
      revision: 0,
      settings: { autoAdd: true, dynamic: true, backgroundStyle: "comet" },
      changes: [
        {
          id: 42,
          reaction: {
            anime,
            at: Date.now(),
            action: "watch",
            feedback: {
              customReasons: ["Nuanced character chemistry"],
              aspects: [
                { key: "artwork", sentiment: "liked" },
                { key: "animation", sentiment: "disliked" },
              ],
              note: "n".repeat(600),
            },
          },
        },
      ],
    });
    assert.equal(response.response.status, 200);
    const synced = (await a.request("/api/account/state")).body;
    assert.deepEqual(synced.settings, { autoAdd: true });
    const saved = synced.reactions[42];
    assert.deepEqual(saved.feedback.aspects, [
      { key: "artwork", sentiment: "liked" },
    ]);
    assert.deepEqual(saved.feedback.customReasons, [
      "Nuanced character chemistry",
    ]);
    assert.equal(saved.feedback.note.length, 500);
    const b = browser(() => app, "2.3.4.5");
    await b.request("/api/session");
    await b.request("/api/account/login", {
      username: "FeedbackViewer",
      password: "testing feedback password",
    });
    assert.deepEqual(
      (await b.request("/api/account/state")).body.reactions[42].feedback,
      saved.feedback,
    );
  } finally {
    db.db.close();
  }
});

test("Cloudflare AI queues saved seen reactions only, never anonymous browsing or watch intentions", async () => {
  const db = storage();
  const options = {
    ...env,
    AI_TASTE_ENRICHMENT: "true",
    AI_DAILY_REQUEST_LIMIT: "40",
    AI: {
      async run() {
        throw Error("Unexpected inference during HTTP request");
      },
    },
  };
  const app = createCloudApp(db, options, {
    interval: 0,
    fetcher: async (url) => {
      if (url.includes("/anime/42"))
        return Response.json({
          id: 42,
          title: "Public title",
          synopsis: "A traveler crosses a mysterious world.",
          nsfw: "white",
          media_type: "tv",
          status: "finished_airing",
        });
      return Response.json({ data: [] });
    },
  });
  const b = browser(() => app);
  await b.request("/api/session");
  await b.request("/api/anime/42");
  const queued = () =>
    db.db.prepare("SELECT COUNT(*) n FROM model_catalog_jobs").get().n;
  assert.equal(queued(), 0, "viewing details must not spend AI allowance");
  await b.request("/api/account/register", {
    username: "Aitester",
    password: "a secure testing password",
  });
  await b.request("/api/account/state", {
    revision: 0,
    changes: [{ id: 42, reaction: { anime, action: "watch", at: 123 } }],
  });
  assert.equal(queued(), 0);
  await b.request("/api/account/state", {
    revision: 1,
    changes: [{ id: 42, reaction: { anime, action: "good", at: 124 } }],
  });
  assert.equal(queued(), 1);
  const d = (await b.request("/api/taste?ids=42")).body.enrichment.model;
  assert.equal(d.analysisMode, "rated-or-seen-compact");
  assert.equal(d.budget.requestsToday, 0);
  assert.equal(d.budget.dailyNeurons, 8000);
  await b.request("/api/account/state", {
    revision: 2,
    changes: [{ id: 42, reaction: null }],
  });
  await app.alarm();
  assert.equal(
    queued(),
    0,
    "Undo before processing cancels the unqualified job",
  );
  db.db.close();
});

test("Android browser fallback returns only to the initiating session, once", async () => {
  const db = storage();
  let exchanges = 0;
  try {
    const app = createCloudApp(db, env, {
      interval: 0,
      fetcher: async (url, options) => {
        if (!url.includes("/token"))
          return Response.json({ id: 77, name: "LinkedViewer" });
        exchanges++;
        assert.equal(
          new URLSearchParams(options.body).get("code"),
          "PROVIDER_CODE",
        );
        return Response.json({
          access_token: "PRIVATE",
          refresh_token: "PRIVATE",
          expires_in: 3600,
        });
      },
    });
    const phone = browser(() => app);
    const chrome = browser(() => app);
    const native = { accept: "application/json" };
    const html = { accept: "text/html,application/xhtml+xml" };
    async function start(client, headers) {
      await client.request("/api/session");
      const { response } = await client.request(
        "/auth/start",
        undefined,
        headers,
      );
      const auth = new URL(response.headers.get("location"));
      assert.equal(
        auth.searchParams.get("redirect_uri"),
        env.PUBLIC_ORIGIN + "/auth/callback",
      );
      return auth.searchParams.get("state");
    }
    const webState = await start(chrome, html);
    assert.ok(!webState.startsWith("android_"));
    const state = await start(phone, native);
    assert.match(state, /^android_/);
    const path = "/auth/callback?state=" + state;
    const denied = await app.fetch(
      new Request(env.PUBLIC_ORIGIN + path + "&error=access_denied", {
        headers: html,
      }),
    );
    assert.match(await denied.text(), /error=access_denied/);
    const page = await app.fetch(
      new Request(env.PUBLIC_ORIGIN + path + "&code=PROVIDER_CODE", {
        headers: html,
      }),
    );
    assert.equal(page.headers.get("set-cookie"), null);
    assert.equal(page.headers.get("cache-control"), "no-store");
    assert.equal(page.headers.get("referrer-policy"), "no-referrer");
    const text = await page.text();
    assert.ok(!text.includes("PROVIDER_CODE"));
    assert.match(text, /scheme=https;package=com\.animeshuffle\.app;end/);
    const code = text.match(/&amp;code=(handoff\.[\w.-]+)#Intent/)[1];
    const callback = path + "&code=" + code;
    const other = browser(() => app);
    assert.equal(
      (await other.request(callback)).response.headers.get("location"),
      "/?auth_error=state",
    );
    assert.equal(exchanges, 0);
    assert.equal(
      (await phone.request(callback, undefined, native)).response.headers.get(
        "location",
      ),
      "/?connected=1",
    );
    assert.equal(
      (await phone.request("/api/session")).body.account.name,
      "LinkedViewer",
    );
    assert.equal(
      (await phone.request(callback, undefined, native)).response.headers.get(
        "location",
      ),
      "/?auth_error=state",
    );
    assert.equal(exchanges, 1);
    assert.equal((await chrome.request("/api/session")).body.account, null);
    assert.equal(
      (
        await chrome.request(
          "/auth/callback?state=" + webState + "&code=PROVIDER_CODE",
          undefined,
          html,
        )
      ).response.headers.get("location"),
      "/?connected=1",
    );
    const direct = browser(() => app);
    const directState = await start(direct, native);
    assert.equal(
      (
        await direct.request(
          "/auth/callback?state=" + directState + "&code=PROVIDER_CODE",
          undefined,
          native,
        )
      ).response.headers.get("location"),
      "/?connected=1",
    );
  } finally {
    db.db.close();
  }
});
