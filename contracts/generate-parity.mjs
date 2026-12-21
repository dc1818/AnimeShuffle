// Run from the AnimeShuffle repository root. Only synthetic data goes into the fixture.
import { strict as assert } from "node:assert";
import { execFileSync } from "node:child_process";
import { writeFileSync } from "node:fs";
import { resolve } from "node:path";
import { pathToFileURL } from "node:url";

const output = process.argv[2];
if (!output) throw new Error("Pass an output JSON filename. Existing files are protected.");
const web = (file) => import(pathToFileURL(resolve("src/lib", file + ".js")).href);
const { chooseNextBatch, eligibleCandidates, rankRecommendations } = await web("recommend");
const { combinedWatchlist, orderWatchlist, missingMalPlans } = await web("watchlist");
const { normalizePreferences, matchesPreferences } = await web("preferences");
const { swipeChoice } = await web("discover-swipe");
const { recommendationsUnlocked } = await web("recommendation-access");
const { activeSkipCooldowns, SKIP_COOLDOWN_MS } = await web("skip-cooldown");
const sha = execFileSync("git", ["rev-parse", "HEAD"], { encoding: "utf8" }).trim();
const now = 1796947200000;
const genres = [["Drama"], ["Action", "Sci-Fi"], ["Comedy"], ["Fantasy", "Adventure"]];
function anime(id, extra = {}) {
  return {
    id, title: "Sample " + id, genres: genres[id % genres.length],
    year: 2005 + id % 20, studios: ["Studio " + (id % 3)],
    synopsis: id % 2 ? "Rivals build a team to reach the final match." : "Friends unravel a mystery on an island.",
    episodes: [12, 26, 49, 84][id % 4], duration: 24, format: "tv",
    members: 17000 * id, score: 6 + (id % 9) / 4, nsfw: "white",
    status: "finished_airing", prequels: [], recommendations: [], ...extra,
  };
}
const pool = Array.from({ length: 30 }, (_, index) => anime(index + 1));
pool.push(anime(31, { prequels: [99] }), anime(32, { nsfw: "black" }),
  anime(33, { status: "not_yet_aired" }), anime(34, { format: "movie", episodes: 1, duration: 92 }));
function history(count) {
  return Object.fromEntries(Array.from({ length: count }, (_, i) => {
    const id = i < 8 ? i + 1 : 100 + i;
    return [id, { action: ["good", "bad", "watch", "nope"][i % 4], anime: anime(id), at: now - 1000 * (i + 1) }];
  }));
}
const list = [
  anime(3, { listStatus: { status: "completed", score: 8 } }),
  anime(7, { listStatus: { status: "plan_to_watch" } }),
  anime(9, { listStatus: { status: "watching", score: 7 } }),
  anime(10, { listStatus: { status: "plan_to_watch" }, duration: 0, score: null }),
];
const scenarios = [
  { name: "cold", reactions: {}, list: [], preferences: {}, skipped: [], draw: 0.85 },
  { name: "personalized", reactions: history(50), list, preferences: {}, skipped: [15], draw: 0.8 },
  { name: "explore", reactions: history(8), list, preferences: { favoriteGenres: ["Comedy"] }, skipped: [15], draw: 0.36 },
  { name: "filtered", reactions: history(8), list, preferences: { formats: ["series"], lengths: ["short", "standard"], finishedOnly: true }, skipped: [12], draw: 0.12 },
];
for (const scenario of scenarios) {
  const { reactions, preferences, skipped, draw } = scenario;
  const options = { reactions, preferences, list: scenario.list, skipped: new Set(skipped) };
  const draws = [draw, ...Array.from({ length: pool.length }, (_, i) => ((i * 37 + 23) % 101 + 0.5) / 101)];
  let cursor = 0;
  const discovered = chooseNextBatch(pool, { ...options, random: () => draws[cursor++] });
  assert.ok(cursor <= draws.length);
  scenario.randomDraws = draws.slice(0, cursor);
  const ranked = rankRecommendations(pool, options);
  scenario.expected = {
    normalizedPreferences: normalizePreferences(preferences),
    eligibleIds: eligibleCandidates(pool, options).map(a => a.id),
    discover: discovered.map(p => ({ id: p.anime.id, label: p.discoveryLabel })),
    ranked: ranked.map(p => ({ id: p.anime.id, score: p.score, tier: p.tier })),
  };
  assert.ok(discovered.length && ranked.length);
  assert.ok(ranked.every(p => Number.isFinite(p.score)));
  assert.ok(!scenario.expected.eligibleIds.some(id => id === 31 || id === 32));
}
const saves = { ...history(8), 11: { action: "watch", at: now, anime: anime(11) } };
const merged = combinedWatchlist(saves, list);
const sorts = ["match", "newest", "oldest", "shortest", "longest", "highest-rated", "lowest-rated"];
const watchlist = {
  reactions: saves, list,
  expected: {
    entries: merged.map(({ anime, site, mal, addedAt }) => ({ id: anime.id, site, mal, addedAt })),
    missingPlanIds: missingMalPlans(saves, list).map(entry => entry.anime.id),
    sortIds: Object.fromEntries(sorts.map(sort => [sort,
      orderWatchlist(merged, { reactions: saves, list, sort }).map(entry => entry.anime.id)])),
  },
};
assert.deepEqual(watchlist.expected.missingPlanIds, [11]);
const gestures = [[-72, 0], [72, 0], [0, -72], [0, 72], [70, 0], [80, 76], [100, 80]]
  .map(([dx, dy]) => ({ dx, dy, action: swipeChoice(dx, dy) }));
const lengths = ["short", "standard", "medium", "long", "very-long"].map(length => {
  const input = [1, 13, 14, 26, 27, 49, 50, 99, 100];
  const preferences = normalizePreferences({ lengths: [length] });
  return { length, input, matching: input.filter(episodes => matchesPreferences(anime(901, { episodes }), preferences)) };
});
const until = { 41: now, 42: now + 1, 43: now + SKIP_COOLDOWN_MS, 44: now + SKIP_COOLDOWN_MS + 1 };
const cooldown = { now, until, expected: activeSkipCooldowns(until, now) };
const unlock = [49, 50].map(count => ({ count, expected: recommendationsUnlocked(history(count)) }));
assert.deepEqual(unlock.map(row => row.expected), [false, true]);
const fixture = { schema: 1, source: sha, pool, scenarios, watchlist, gestures, lengths, cooldown, unlock };
writeFileSync(output, JSON.stringify(fixture, null, 2) + "\n", { flag: "wx" });
console.log("Wrote", output, "from", sha, "using", scenarios.length, "ranking scenarios.");
