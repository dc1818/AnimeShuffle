import { resolvedMedia } from "./media-fixture.mjs";
import { seedRecommendationHistory } from "./recommendation-fixture.mjs";
import test from "node:test";
import assert from "node:assert/strict";
import { mkdtemp, rm } from "node:fs/promises";
import { pathToFileURL } from "node:url";
import path from "node:path";
import { build } from "esbuild";
import { JSDOM } from "jsdom";
import React, { act } from "react";
import { createRoot } from "react-dom/client";
import { createAnimeStore } from "../src/lib/store.js";

// Render real React components in jsdom. Native dialog/canvas layout still needs
// a real browser; the dialog methods below only emulate opening/closing for events.
for (const [staticMode, android] of [
  [false, false],
  [true, false],
  [false, true],
])
  test(`React interface preserves onboarding and discovery (${staticMode ? "Pages" : android ? "Android" : "server"})`, async () => {
    const folder = await mkdtemp(path.resolve(".react-test-"));
    const outfile = path.join(folder, "App.mjs");
    await build({
      entryPoints: ["src/App.jsx"],
      outfile,
      bundle: true,
      platform: "node",
      format: "esm",
      jsx: "automatic",
      packages: "external",
    });
    const { App } = await import(pathToFileURL(outfile));
    const dom = new JSDOM('<div id="root"></div>', {
      url: staticMode
        ? "https://dc1818.github.io/AnimeShuffle/"
        : "http://localhost:5173",
    });
    for (const name of [
      "window",
      "document",
      "location",
      "sessionStorage",
      "localStorage",
    ])
      globalThis[name] = dom.window[name];
    globalThis.IS_REACT_ACT_ENVIRONMENT = true;
  const restoreMedia = resolvedMedia(dom.window);
    if (android)
      Object.defineProperty(dom.window.navigator, "userAgent", {
        value:
          "Mozilla/5.0 (Linux; Android 14) Chrome/130 Mobile Safari/537.36",
      });
    if (staticMode) document.documentElement.dataset.hosting = "pages";
    dom.window.HTMLDialogElement.prototype.showModal = function () {
      this.setAttribute("open", "");
      // Native showModal moves focus before effects that select a details tab.
      if (this.matches(".details-card")) this.querySelector("button")?.focus();
    };
    dom.window.HTMLDialogElement.prototype.close = function () {
      this.removeAttribute("open");
    };
    const store = createAnimeStore({
      storage: localStorage,
      staticMode,
      request: async () => {
        assert.equal(staticMode, false, "Pages must not call server endpoints");
        return new Response(
          JSON.stringify({
            configured: false,
            connected: false,
            csrf: "fixture",
          }),
        );
      },
    });
    const root = createRoot(document.getElementById("root"));
    const button = (text) =>
      [...document.querySelectorAll("button, nav a")].find(
        (b) => (b.getAttribute("aria-label") || b.textContent.trim()) === text,
      );
    async function click(text) {
      const element = button(text);
      assert.ok(element, `Missing button: ${text}`);
      await act(async () => element.click());
    }
    try {
      await act(async () => {
        root.render(React.createElement(App, { store }));
        await store.initialize();
      });
      if (android) {
        assert.ok(document.querySelector(".android-app-sheet[open]"));
        assert.equal(
          document.querySelectorAll("dialog[open]").length,
          1,
          "invitation must not stack over onboarding",
        );
        assert.equal(button("Download Android app").disabled, true);
        await click("Download Android app");
        assert.ok(document.querySelector(".android-app-sheet[open]"));
        await click("Continue on website");
        assert.equal(document.querySelector(".android-app-sheet"), null);
        assert.equal(
          localStorage.getItem("anime-shuffle:android-app-choice:v1"),
          "website",
        );
        assert.equal(
          document.querySelectorAll("dialog[open]").length,
          1,
          "normal onboarding resumes after choosing website",
        );
      }
      assert.equal(
        document.getElementById("anime-title"),
        null,
        "No cards before onboarding",
      );
      if (staticMode) {
        assert.equal(document.querySelector('a[href="/auth/start"]'), null);
        assert.equal(button("Create an Anime Shuffle account"), undefined);
        assert.equal(
          document.querySelector(".brand").href,
          "https://dc1818.github.io/AnimeShuffle/",
        );
        assert.equal(
          document.querySelector(".brand img").src,
          "https://dc1818.github.io/AnimeShuffle/assets/logo.png",
        );
        await click("Start shuffling");
      } else {
        assert.ok(
          document.querySelector(
            'a[href="https://myanimelist.net/register.php"]',
          ),
        );
        assert.ok(document.querySelector('a[href="/auth/start"]'));
        assert.ok(button("Create an Anime Shuffle account"));
        await click("Try without logging in");
      }
      assert.ok(document.querySelector("dialog[open]"));
      assert.equal(button("Start shuffling").disabled, false);
      await click("Start shuffling");
      assert.equal(document.querySelector("dialog"), null);
      const firstChosen = store.getSnapshot().current;
      const firstTitle = document.getElementById("anime-title").textContent;
      assert.ok(firstChosen?.id && firstTitle);

      if (staticMode)
        assert.ok(
          document
            .querySelector(".poster")
            .src.startsWith("https://cdn.myanimelist.net/"),
        );
      await click("More details");
      assert.ok(
        document.querySelector("dialog#details-card[open]"),
        "Discover details must overlay at desktop and phone widths",
      );
      assert.equal(document.body.style.overflow, "hidden");
      await click("Hide details");
      assert.equal(document.getElementById("details-card"), null);
      assert.equal(
        document.querySelector(".discover-layout .why-toggle"),
        null,
      );
      const whyOpener = button("More details");
      whyOpener.focus();
      await click("More details");
      await click("Why this pick?");
      assert.equal(
        document.querySelector('[role="tab"][aria-selected="true"]')
          .textContent,
        "Why this pick?",
        "Direct explanation opens the actual Why tab in both hosting modes",
      );
      assert.equal(document.querySelector(".reaction-feedback"), null);
      await act(async () =>
        document.querySelector('[aria-label="Close anime details"]').click(),
      );
      assert.equal(
        document.activeElement,
        whyOpener,
        "Closing explanations returns keyboard focus to their opener",
      );
      await click("More details");
      await click("Why this pick?");
      assert.equal(
        document.querySelector('[role="tab"][aria-selected="true"]')
          .textContent,
        "Why this pick?",
        "Direct explanation switches an already-open details panel",
      );
      await click("Hide details");
      // Keyboard numbers are present in button text, so dispatch by class for reactions.
      await act(async () => document.querySelector(".reaction.watch").click());
      assert.equal(
        store.getSnapshot().reactions[firstChosen.id].action,
        "watch",
      );
      assert.equal(document.getElementById("toast"), null);
      assert.ok(
        document.querySelector('[aria-label="New watchlist additions"]'),
      );
      await act(async () =>
        [...document.querySelectorAll("nav a")]
          .find((b) => b.textContent.includes("Watchlist"))
          .click(),
      );
      assert.equal(
        document.querySelector('[aria-label="New watchlist additions"]'),
        null,
      );
      await click("Discover");
      await click("Recommendations");
      assert.match(
        document.querySelector(".recommendations-page").textContent,
        /1 \/ 50 reactions/,
      );
      assert.equal(store.getSnapshot().recommendationsReady, false);
      await click("Discover");
      await act(async () => {
        seedRecommendationHistory(store);
        store.notify("");
      });
      assert.ok(document.querySelector(".nav-new-badge"));
      assert.match(
        document.querySelector(".recommendations-unlock-toast").textContent,
        /Recommendations unlocked/,
      );
      await act(async () =>
        [...document.querySelectorAll("nav a")]
          .find((b) => b.textContent.includes("Recommendations"))
          .click(),
      );
      assert.equal(document.querySelector(".nav-new-badge"), null);
      assert.equal(
        document.querySelector(".recommendations-unlock-toast"),
        null,
      );
      // Saved picks and the current Discover card do not reappear in recommendations.
      // Discovery and recommendations intentionally yield to the browser. Wait
      // for the completed state instead of assuming a single React flush is enough.
      for (
        let attempt = 0;
        attempt < 100 && !store.getSnapshot().recommendationsReady;
        attempt++
      )
        await act(async () => {
          await new Promise((resolve) => setTimeout(resolve, 10));
        });
      assert.equal(document.querySelectorAll(".leaderboard-row").length, 5);
      assert.equal(
        document
          .querySelector(".leaderboard-number")
          .getAttribute("aria-label"),
        "Gold, Rank 1",
      );
      assert.equal(document.querySelectorAll(".medal-1").length, 1);
      const toggles = [...document.querySelectorAll(".leaderboard-toggle")];
      assert.equal(toggles[0].getAttribute("aria-expanded"), "true");
      await act(async () => toggles[1].click());
      assert.equal(toggles[0].getAttribute("aria-expanded"), "false");
      assert.equal(toggles[1].getAttribute("aria-expanded"), "true");
      assert.equal(document.querySelectorAll(".ranked-card").length, 1);
      await act(async () => toggles[1].click());
      assert.equal(document.querySelectorAll(".ranked-card").length, 0);
      await act(async () => toggles[0].click());

      assert.equal(
        document.querySelectorAll(".ranked-card .reaction").length,
        4,
      );
      await act(async () =>
        document.querySelector(".ranked-card .details-toggle").click(),
      );
      assert.ok(document.getElementById("details-card"));
      const firstId = Number(
        document
          .querySelector(".ranked-card .details-toggle")
          .id.split("-")
          .pop(),
      );
      await act(async () =>
        document.querySelector(".ranked-card .reaction.nope").click(),
      );
      assert.equal(store.getSnapshot().reactions[firstId].action, "nope");
      assert.equal(document.querySelectorAll(".leaderboard-row").length, 4);
      assert.equal(
        document.getElementById(`recommendation-heading-${firstId}`),
        null,
      );
      assert.equal(document.querySelector("dialog[open]"), null);
      await act(async () =>
        document.querySelector(".recommendation-confirmation button").click(),
      );
      assert.equal(document.querySelectorAll(".leaderboard-row").length, 5);
      assert.ok(document.getElementById(`recommendation-heading-${firstId}`));

      await act(async () =>
        document.querySelector(".ranked-card .reaction.watch").click(),
      );
      assert.equal(
        document.getElementById(`recommendation-heading-${firstId}`),
        null,
        "Saving removes the title immediately from visible recommendations",
      );
      assert.equal(store.getSnapshot().reactions[firstId].action, "watch");
      await act(async () => [...document.querySelectorAll("nav a")][1].click());
      assert.equal(document.querySelectorAll(".saved-card").length, 2);
      await click("Recommendations");
      assert.equal(document.querySelectorAll(".leaderboard-row").length, 4);
      assert.equal(
        document.getElementById(`recommendation-heading-${firstId}`),
        null,
      );
      await click("Refresh picks");
      for (
        let n = 0;
        n < 100 &&
        (store.getSnapshot().busy ||
          store.getSnapshot().recommendationsLoading);
        n++
      )
        await act(async () => {
          await new Promise((resolve) => setTimeout(resolve, 5));
        });
      assert.equal(
        document.querySelectorAll(".leaderboard-row.reacted").length,
        0,
      );
      assert.equal(document.querySelectorAll(".leaderboard-row").length, 4);
      assert.equal(
        document.getElementById(`recommendation-heading-${firstId}`),
        null,
      );
      await click("Undo last reaction");
      await act(async () => [...document.querySelectorAll("nav a")][1].click());
      assert.equal(document.querySelectorAll(".saved-card").length, 1);
      await click("Discover");
      await click("Undo");
      assert.equal(
        document.getElementById("anime-title").textContent,
        firstTitle,
      );
      assert.equal(
        Object.keys(store.getSnapshot().reactions).filter(
          (id) => Number(id) < 9000000,
        ).length,
        0,
      );
      for (const action of ["good", "bad", "nope"]) {
        await click("More details");
        await act(async () =>
          document.querySelector(".reaction." + action).click(),
        );
        assert.equal(document.getElementById("details-card"), null);
        assert.equal(
          store.getSnapshot().reactions[firstChosen.id].action,
          action,
        );
        await click("Undo");
      }
      await click("More details");
      await click("Skip");
      assert.equal(document.getElementById("details-card"), null);
      assert.notEqual(
        document.getElementById("anime-title").textContent,
        firstTitle,
      );
      await click("More details");
      await click("Undo");
      assert.equal(document.getElementById("details-card"), null);
      assert.equal(
        document.getElementById("anime-title").textContent,
        firstTitle,
      );
      assert.equal(
        Object.keys(store.getSnapshot().reactions).filter(
          (id) => Number(id) < 9000000,
        ).length,
        0,
      );
      await act(async () =>
        document.querySelector('[aria-label="Open settings"]').click(),
      );
      if (!staticMode) {
        await click("Help");
        assert.equal(button("Download APK").disabled, true);
        assert.match(
          document.querySelector("dialog").textContent,
          /APK download · Coming soon/,
        );
        assert.doesNotMatch(
          document.querySelector("dialog").textContent,
          /Add to home screen|Installs from your browser|Install Anime Shuffle/i,
        );
      }
      await click("Viewing preferences");
      assert.doesNotMatch(
        document.querySelector("dialog").textContent,
        /Add to home screen|Installs from your browser|Install Anime Shuffle/i,
      );
      await click("Format & length");
      await act(async () =>
        [...document.querySelectorAll(".panel-checks label")]
          .find((element) => element.textContent.startsWith("Movies"))
          .querySelector("input")
          .click(),
      );
      await act(async () => new Promise((resolve) => setTimeout(resolve, 30)));
      assert.equal(
        document.querySelector(".panel-save-status").textContent,
        "Preferences saved",
      );
      assert.equal(
        store.getSnapshot().current.title,
        firstChosen.title,
        "Saving filters must not replace the loaded card",
      );
      assert.deepEqual(store.getSnapshot().preferences.formats, ["movies"]);
      assert.ok(
        document
          .querySelector(".runtime-estimate")
          .textContent.includes("total"),
      );
    } finally {
      await act(async () => root.unmount());
      restoreMedia();
      dom.window.close();
      await rm(folder, { recursive: true, force: true });
    }
  });

test("Watchlist entry refreshes MAL once per visit while focus and idle time leave the list alone", async () => {
  const folder = await mkdtemp(path.resolve(".react-test-"));
  const outfile = path.join(folder, "App.mjs");
  await build({
    entryPoints: ["src/App.jsx"],
    outfile,
    bundle: true,
    platform: "node",
    format: "esm",
    jsx: "automatic",
    packages: "external",
  });
  const { App } = await import(pathToFileURL(outfile));
  const dom = new JSDOM('<div id="root"></div>', {
    url: "http://localhost:5173",
    pretendToBeVisual: true,
  });
  for (const name of [
    "window",
    "document",
    "location",
    "sessionStorage",
    "localStorage",
  ])
    globalThis[name] = dom.window[name];
  globalThis.IS_REACT_ACT_ENVIRONMENT = true;
  const restoreMedia = resolvedMedia(dom.window);
  const resolvedFetch = globalThis.fetch;
  const pendingMedia = [];
  globalThis.fetch = (url, options) => String(url).startsWith('/api/trailer/')
    ? new Promise(resolve => pendingMedia.push(resolve))
    : resolvedFetch(url, options);
  const intervals = [];
  const setInterval = window.setInterval.bind(window);
  window.setInterval = (callback, delay) => {
    intervals.push(delay);
    return setInterval(callback, delay);
  };
  let clock = 100000,
    entries = [],
    reads = 0;
  const anime = {
    id: 1,
    title: "Loaded card",
    genres: ["Action"],
    nsfw: "white",
    format: "tv",
    ageRating: "pg_13",
    status: "finished_airing",
    prequels: [],
  };
  localStorage.setItem(
    "anime-shuffle:7",
    JSON.stringify({ onboardingComplete: true }),
  );
  const store = createAnimeStore({
    storage: localStorage,
    now: () => clock,
    request: async (url) => {
      const ok = (value) => Response.json(value);
      if (url === "/api/session")
        return ok({ configured: true, connected: true });
      if (url === "/api/profile") return ok({ id: 7 });
      if (url.startsWith("/api/list")) {
        reads++;
        return ok({ data: entries, nextOffset: null });
      }
      if (url.startsWith("/api/catalog"))
        return ok({
          data: [anime, { ...anime, id: 2, title: "Next card" }],
          nextOffset: null,
        });
      if (url.startsWith("/api/anime/"))
        return ok({ ...anime, id: Number(url.split("/").pop()) });
      if (url.startsWith("/api/taste")) return ok({ profiles: {} });
      throw Error(url);
    },
  });
  const root = createRoot(document.getElementById("root"));
  try {
    await act(async () => {
      root.render(React.createElement(App, { store }));
      await store.initialize();
    });
    assert.equal(document.getElementById('anime-title'), null);
    await act(async () => {
      document.dispatchEvent(new window.KeyboardEvent('keydown', {key:'1', bubbles:true}));
      document.dispatchEvent(new window.KeyboardEvent('keydown', {key:'i', bubbles:true}));
    });
    assert.equal(Object.keys(store.getSnapshot().reactions).length, 0, 'shortcuts cannot rate a hidden card');
    assert.equal(document.querySelector('.details-card'), null);
    await act(async () => {
      globalThis.fetch = resolvedFetch;
      for (const resolve of pendingMedia) resolve(Response.json({videoId:null, trailers:[]}));
    });
    const displayed = store.getSnapshot().current;
    const card = document.getElementById("anime-title");
    assert.ok(card);
    entries = [
      { ...displayed, listStatus: { status: "plan_to_watch", score: 0 } },
    ];
    clock += 300001;
    await act(async () => {
      window.dispatchEvent(new dom.window.Event("focus"));
      document.dispatchEvent(new dom.window.Event("visibilitychange"));
    });
    assert.equal(reads, 1, "Focus and visibility never fetch the MAL list");
    assert.deepEqual(intervals, [], "No account polling timer is registered");
    assert.equal(document.getElementById("anime-title"), card);
    const visit = async (page) =>
      act(async () => document.querySelector(`nav a[href="#${page}"]`).click());
    await visit("watchlist");
    assert.equal(reads, 2);
    assert.match(document.querySelector(".saved-card").textContent, /Loaded card/);
    await visit("discover");
    assert.equal(store.getSnapshot().current, displayed);
    assert.ok(document.getElementById("anime-title"));
    assert.equal(store.getSnapshot().discoveryLoading, false);
    assert.ok(
      [...document.querySelectorAll(".reaction")].every((b) => b.disabled),
    );
    const skip = [...document.querySelectorAll("button, nav a")].find(
      (b) => b.textContent.trim() === "Skip",
    );
    assert.equal(skip.disabled, false);
    assert.match(document.body.textContent, /now on your MyAnimeList/);
    await visit("watchlist");
    assert.equal(reads, 3, "Reopening refreshes even within the old interval");
    await visit("discover");
    await act(async () => {
      await store.skip();
    });
    assert.notEqual(store.getSnapshot().current?.id, displayed.id);
  } finally {
    await act(async () => root.unmount());
    restoreMedia();
      dom.window.close();
    await rm(folder, { recursive: true, force: true });
  }
});
