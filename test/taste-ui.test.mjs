import { unlockedReactions } from "./recommendation-fixture.mjs";
import test from "node:test";
import assert from "node:assert/strict";
import { mkdtemp, rm } from "node:fs/promises";
import { pathToFileURL } from "node:url";
import path from "node:path";
import { build } from "esbuild";
import { JSDOM } from "jsdom";
import React, { act } from "react";

import { defaultPreferences } from "../src/lib/preferences.js";

test("favorite autocomplete shows covers, selects three, supports removal and genre choices", async () => {
  const folder = await mkdtemp(path.resolve(".react-test-"));
  const outfile = path.join(folder, "Taste.mjs");
  await build({
    entryPoints: ["src/components/TasteSetup.jsx"],
    outfile,
    bundle: true,
    platform: "node",
    format: "esm",
    jsx: "automatic",
    packages: "external",
  });
  const { TasteSetup } = await import(pathToFileURL(outfile));
  const dom = new JSDOM('<div id="root"></div>', {
    url: "http://localhost:5173",
  });
  globalThis.window = dom.window;
  globalThis.document = dom.window.document;
  globalThis.IS_REACT_ACT_ENVIRONMENT = true;
  const fixture = [1, 2, 3].map((id) => ({
    id,
    title: `Anime ${id}`,
    genres: ["Action"],
    status: "finished_airing",
    image: `https://cdn.myanimelist.net/images/anime/1/${id}.jpg`,
  }));
  const store = { searchAnime: async () => fixture };
  let current;
  function Wrapper() {
    const [value, setValue] = React.useState(defaultPreferences);
    current = value;
    return React.createElement(TasteSetup, { value, setValue, store });
  }
  const { createRoot } = await import("react-dom/client");
  const root = createRoot(document.getElementById("root"));
  try {
    await act(async () => root.render(React.createElement(Wrapper)));
    await act(async () =>
      [...document.querySelectorAll("button")]
        .find((b) => b.textContent === "Action")
        .click(),
    );
    assert.deepEqual(current.favoriteGenres, ["Action"]);
    const input = document.getElementById("favorite-search");
    for (let i = 0; i < 3; i++) {
      // React tracks direct value assignment, so use the native setter to emulate typing.
      await act(async () => {
        Object.getOwnPropertyDescriptor(
          dom.window.HTMLInputElement.prototype,
          "value",
        ).set.call(input, `Search ${i}`);
        input.dispatchEvent(new dom.window.Event("input", { bubbles: true }));
      });
      await act(async () => await new Promise((r) => setTimeout(r, 400)));
      assert.ok(document.querySelector(".favorite-results img"));
      await act(async () =>
        document.querySelector(".favorite-results button").click(),
      );
    }
    assert.equal(current.favoriteAnime.length, 3);
    assert.equal(input.disabled, true);
    await act(async () =>
      document.querySelector(".favorite-selections button").click(),
    );
    assert.equal(current.favoriteAnime.length, 2);
    assert.equal(input.disabled, false);
  } finally {
    await act(async () => root.unmount());
    dom.window.close();
    await rm(folder, { recursive: true, force: true });
  }
});

test("returning accounts edit viewing filters without repeating onboarding or changing auto-add", async () => {
  const folder = await mkdtemp(path.resolve(".react-test-"));
  const outfile = path.join(folder, "Onboarding.mjs");
  await build({
    entryPoints: ["src/components/Onboarding.jsx"],
    outfile,
    bundle: true,
    platform: "node",
    format: "esm",
    jsx: "automatic",
    packages: "external",
  });
  const { ViewingPreferences } = await import(pathToFileURL(outfile));
  const dom = new JSDOM('<div id="root"></div>', {
    url: "http://localhost:5173",
  });
  globalThis.window = dom.window;
  globalThis.document = dom.window.document;
  globalThis.IS_REACT_ACT_ENVIRONMENT = true;
  const { createRoot } = await import("react-dom/client");
  const root = createRoot(document.getElementById("root"));
  const preferences = {
    ...defaultPreferences(),
    favoriteGenres: ["Action"],
    favoriteAnime: [{ id: 1, title: "Favorite" }],
  };
  let saved,
    failSave = false;
  const store = {
    saveViewingPreferences: async (...args) => {
      if (failSave) throw new Error("Storage unavailable");
      saved = args;
    },
    searchAnime: async () => [],
  };
  const state = {
    preferences,
    settings: { autoAdd: true },
    session: { connected: true, account: { id: "mal:7" } },
    onboardingComplete: true,
  };
  try {
    await act(async () =>
      root.render(
        React.createElement(ViewingPreferences, {
          state,
          store,
          onComplete() {},
        }),
      ),
    );
    assert.doesNotMatch(
      document.body.textContent,
      /Pick three anime|Sync existing saves and imports/,
    );
    for (const text of [
      "Favorite anime",
      "Any genre",
      "Format & length",
      "Content & audience",
      "Advanced filters",
    ])
      assert.ok(document.body.textContent.includes(text));
    const section = async (label) =>
      act(async () =>
        [...document.querySelectorAll(".panel-navigation button")]
          .find((b) => b.textContent === label)
          .click(),
      );
    assert.equal(
      document.querySelector('[aria-label="Finished shows only"]'),
      null,
      "Only the chosen section mounts",
    );

    assert.equal(
      saved,
      undefined,
      "Opening preferences must not trigger a write",
    );
    assert.ok(
      ![...document.querySelectorAll("button")].some(
        (b) => b.textContent === "Save preferences",
      ),
    );
    await act(async () =>
      [...document.querySelectorAll("button")]
        .find((b) => b.textContent === "Any genre")
        .click(),
    );

    assert.deepEqual(saved[0].favoriteGenres, []);
    assert.deepEqual(saved[0].favoriteAnime, preferences.favoriteAnime);
    await act(async () =>
      [...document.querySelectorAll("button")]
        .find((b) => b.textContent === "Drama")
        .click(),
    );

    assert.deepEqual(saved[0].favoriteGenres, ["Drama"]);
    assert.match(
      document.querySelector(".panel-save-status").textContent,
      /Preferences saved$/,
    );
    assert.match(document.body.textContent, /These interests guide your picks/);
    assert.equal(
      [...document.querySelectorAll(".genre-choices button")]
        .find((b) => b.textContent === "Drama")
        .getAttribute("aria-pressed"),
      "true",
    );
    assert.ok(!document.body.textContent.includes("Avant Garde"));
    await section("Advanced filters");
    const movieSwitch = document.querySelector(
      '[aria-label="Include non-canon movies"]',
    );
    assert.equal(movieSwitch.checked, false);
    await act(async () => movieSwitch.click());
    await section("Taste");
    await act(async () =>
      [...document.querySelectorAll("button")]
        .find((b) => b.textContent === "Experimental")
        .click(),
    );

    assert.equal(saved[0].includeNonCanonMovies, true);
    assert.deepEqual(saved[0].favoriteGenres, ["Drama", "Avant Garde"]);
    failSave = true;
    await act(async () =>
      [...document.querySelectorAll("button")]
        .find((b) => b.textContent === "Any genre")
        .click(),
    );
    assert.match(
      document.querySelector(".panel-save-status").textContent,
      /Changes need attention$/,
    );
    assert.match(
      document.querySelector('[role="alert"]').textContent,
      /Storage unavailable/,
    );
    failSave = false;
    await act(async () =>
      [...document.querySelectorAll("button")]
        .find((b) => b.textContent === "Retry")
        .click(),
    );
    assert.deepEqual(saved[0].favoriteGenres, []);
    assert.match(
      document.querySelector(".panel-save-status").textContent,
      /Preferences saved$/,
    );

    await act(async () =>
      root.render(
        React.createElement(ViewingPreferences, {
          state: { ...state, onboardingComplete: false },
          store,
          onComplete() {},
        }),
      ),
    );
    assert.match(document.body.textContent, /Pick three anime/);
    assert.match(document.body.textContent, /Genres and themes/);
    assert.match(document.body.textContent, /Sync existing saves and imports/);
    // First-use setup can continue without choosing a preference.
    await act(async () =>
      root.render(
        React.createElement(ViewingPreferences, {
          key: "fresh",
          state: {
            ...state,
            preferences: defaultPreferences(),
            settings: { autoAdd: false },
            onboardingComplete: false,
          },
          store,
          onComplete() {},
        }),
      ),
    );
    const button = (text) =>
      [...document.querySelectorAll("button")].find(
        (b) => b.textContent === text,
      );
    assert.equal(button("Start shuffling").disabled, false);
    assert.equal(document.querySelector(".preference-advanced").open, false);
    await act(async () => button("Anything").click());
    assert.equal(button("Start shuffling").disabled, false);
    assert.equal(button("Surprise me — any anime"), undefined);
  } finally {
    await act(async () => root.unmount());
    dom.window.close();
    await rm(folder, { recursive: true, force: true });
  }
});

test("watchlist labels MAL update time and requires a cancellable removal confirmation", async () => {
  const folder = await mkdtemp(path.resolve(".react-test-"));
  const outfile = path.join(folder, "Watchlist.mjs");
  await build({
    entryPoints: ["src/components/Watchlist.jsx"],
    outfile,
    bundle: true,
    platform: "node",
    format: "esm",
    jsx: "automatic",
    packages: "external",
  });
  const { Watchlist } = await import(pathToFileURL(outfile));
  const dom = new JSDOM('<div id="root"></div>', {
    url: "http://localhost:5173",
  });
  globalThis.window = dom.window;
  globalThis.document = dom.window.document;
  globalThis.IS_REACT_ACT_ENVIRONMENT = true;
  dom.window.HTMLDialogElement.prototype.showModal = function () {
    this.setAttribute("open", "");
  };
  const { createRoot } = await import("react-dom/client");
  const root = createRoot(document.getElementById("root"));
  const anime = {
    id: 1,
    title: "Planned show",
    genres: ["Action"],
    format: "tv",
    episodes: 12,
    status: "finished_airing",
    listStatus: { status: "plan_to_watch", updated_at: "2026-10-01T12:00:00Z" },
  };
  const calls = [];
  const store = {
    removeSaved: async (...args) => {
      calls.push(args);
      return { removed: true };
    },
  };
  const state = {
    preferences: defaultPreferences(),
    reactions: { 1: { anime, action: "watch", at: 1700000000000 } },
    list: [anime],
    settings: { autoAdd: false },
    session: { connected: true },
  };
  const button = (text) =>
    [...document.querySelectorAll("button")].find(
      (b) => b.textContent === text,
    );
  try {
    await act(async () =>
      root.render(React.createElement(Watchlist, { state, store })),
    );
    assert.equal(
      document.querySelector(".saved-source").textContent,
      "Shuffle + MAL",
    );
    assert.equal(
      button("Import watchlist").closest(".watchlist-tools") ===
        button("Export watchlist").closest(".watchlist-tools"),
      true,
    );
    assert.ok(button("Import watchlist").classList.contains("outline"));
    assert.equal(document.querySelector(".watchlist-import"), null);
    const fileInput = document.querySelector('input[type="file"]');
    Object.defineProperty(fileInput, "files", {
      configurable: true,
      value: [{ name: "wrong.json", size: 2, text: async () => "{}" }],
    });
    await act(async () =>
      fileInput.dispatchEvent(
        new dom.window.Event("change", { bubbles: true }),
      ),
    );
    assert.match(document.body.textContent, /Unsupported backup/);

    assert.match(document.body.textContent, /MAL last updated/);
    await act(async () => button("Remove").click());
    assert.equal(calls.length, 0);
    assert.ok(document.querySelector("dialog[open]"));
    await act(async () => button("Cancel").click());
    assert.equal(calls.length, 0);
    await act(async () => button("Remove").click());
    await act(async () => button("Remove from both").click());
    assert.deepEqual(calls, [[1, true]]);
  } finally {
    await act(async () => root.unmount());
    dom.window.close();
    await rm(folder, { recursive: true, force: true });
  }
});

test("recommendation details and page markup stay stable after equivalent background snapshots", async () => {
  const folder = await mkdtemp(path.resolve(".react-test-"));
  const outfile = path.join(folder, "Recommendations.mjs");
  await build({
    entryPoints: ["src/components/Recommendations.jsx"],
    outfile,
    bundle: true,
    platform: "node",
    format: "esm",
    jsx: "automatic",
    packages: "external",
  });
  const { Recommendations } = await import(pathToFileURL(outfile));
  const dom = new JSDOM('<div id="root"></div>', {
    url: "http://localhost:5173",
  });
  globalThis.window = dom.window;
  globalThis.document = dom.window.document;
  globalThis.IS_REACT_ACT_ENVIRONMENT = true;
  window.HTMLDialogElement.prototype.showModal = function () {
    this.setAttribute("open", "");
  };
  window.HTMLDialogElement.prototype.close = function () {
    this.removeAttribute("open");
  };
  const { createRoot } = await import("react-dom/client");
  const root = createRoot(document.getElementById("root"));
  const anime = {
    id: 1,
    // Keep this identity/render regression independent of asynchronous media I/O.
    previewVideoId: "abcdefghijk",
    previewRegionChecked: true,
    title: "One",
    genres: ["Action"],
    format: "tv",
    status: "finished_airing",
    synopsis:
      "No synopsis information has been added to this title. Help improve our database by adding a synopsis",
  };
  let state = {
    ready: true,
    busy: false,
    onboardingComplete: true,
    preferences: { ...defaultPreferences(), favoriteGenres: ["Action"] },
    reactions: unlockedReactions(),
    list: [],
    recommendationsReady: true,
    recommendationPicks: [
      {
        anime,
        tier: 1,
        reason: "A match for you.",
        detailReason: "A familiar adventure.",
      },
    ],
  };
  const store = {
    loadRecommendations() {
      throw Error("Unexpected reload");
    },
  };
  let preferenceOpens = 0;
  const render = () =>
    root.render(
      React.createElement(Recommendations, {
        state,
        store,
        onDiscover() {},
        onPreferences() {
          preferenceOpens++;
        },
      }),
    );
  try {
    await act(async () => render());
    const helpToggle = document.querySelector(
      '[aria-controls="recommendations-help"]',
    );
    const help = document.getElementById("recommendations-help");
    assert.equal(help.hidden, true);
    await act(async () => helpToggle.click());
    assert.equal(help.hidden, false);
    assert.equal(helpToggle.getAttribute("aria-expanded"), "true");
    assert.match(help.textContent, /numeric ratings are optional/);
    await act(async () =>
      document.querySelector(".recommendations-utility").click(),
    );
    assert.equal(preferenceOpens, 1);
    await act(async () => helpToggle.click());
    assert.equal(help.hidden, true);
    assert.equal(document.querySelectorAll(".ranked-card").length, 1);

    await act(async () =>
      [...document.querySelectorAll("button")]
        .find((button) => button.textContent.includes("More details"))
        .click(),
    );
    const details = document.querySelector(".details-card");
    assert.ok(details);
    assert.equal(
      document.querySelector(".synopsis").textContent,
      "No synopsis available.",
    );
    assert.equal(
      document.querySelector(".full-synopsis").textContent,
      "No synopsis available.",
    );
    const markup = document.getElementById("root").innerHTML;
    for (let i = 0; i < 5; i++) {
      state = {
        ...state,
        reactions: unlockedReactions(),
        list: [...state.list],
        recommendationPicks: [...state.recommendationPicks],
      };
      await act(async () => render());
      assert.equal(document.getElementById("root").innerHTML, markup);
      assert.equal(
        document.querySelector(".details-card"),
        details,
        "The details card was not remounted",
      );
      assert.ok(
        [...document.querySelectorAll(".reaction")].every(
          (button) => !button.disabled,
        ),
      );
    }
    await act(async () =>
      document
        .querySelector("dialog")
        .dispatchEvent(new window.Event("cancel", { cancelable: true })),
    );
    assert.equal(document.querySelector("dialog[open]"), null);
    assert.equal(document.querySelector(".why-toggle"), null);
    const more = document.querySelector(".details-toggle");
    more.focus();
    await act(async () => more.click());
    const why = [...document.querySelectorAll('[role="tab"]')].find(
      (tab) => tab.textContent === "Why this pick?",
    );
    await act(async () => why.click());
    assert.ok(document.querySelector("dialog[open]"));
    assert.match(
      document.querySelector('[role="tab"][aria-selected="true"]').textContent,
      /Why this pick/,
    );
    await act(async () =>
      document
        .querySelector("dialog")
        .dispatchEvent(new window.Event("cancel", { cancelable: true })),
    );
    assert.equal(document.activeElement, more);
  } finally {
    await act(async () => root.unmount());
    dom.window.close();
    await rm(folder, { recursive: true, force: true });
  }
});
