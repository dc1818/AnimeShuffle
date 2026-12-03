import { normalizeFeedback } from "./reaction-feedback.js";
import { prepareCardMedia } from "./card-media.js";
import { prepareArtwork } from "./media-artwork.js";
import { loadCatalogPage, publicCatalogPage } from "./catalog-loader.js";
import { nuancedTraits } from "./nuanced-taste.js";
import { createRecommendationEvents } from "./recommendation-events.js";
import { normalizeReactionReason } from "./reaction-reasons.js";
import { readCatalogCache, writeCatalogCache } from "./catalog-cache.js";
import { recommendationsUnlocked } from "./recommendation-access.js";
import { createBrowserBackup, browserLocalStorage } from "./browser-storage.js";
import { guestAnalyticsSnapshot, validGuestToken } from "./guest-analytics.js";
import { matchesTitle } from "./titles.js";
import { BACKGROUND_REFRESH_MS } from "./refresh-policy.js";
import { SKIP_COOLDOWN_MS, activeSkipCooldowns } from "./skip-cooldown.js";
import { createDiagnostics } from "./diagnostics.js";
import { defaultPreferences, normalizePreferences } from "./preferences.js";
import {
  parseWatchlistImport,
  newWatchlistEntries,
  missingMalPlans,
} from "./watchlist.js";
import { createCloudSync } from "./cloud-sync.js";
import { demo } from "./demo.js";
import { isUnreleased } from "./release.js";
import {
  chooseNext,
  chooseNextBatch,
  eligibleCandidates,
  detailedExplanation,
  buildTaste,
  recommendationSeeds,
  isEligible,
  rankRecommendations,
  preferenceWeight,
  REACTIONS,
} from "./recommend.js";

/**
 * Application state and asynchronous commands, independent of the DOM.
 * React subscribes through useSyncExternalStore. Keeping API orchestration here
 * makes reaction/Undo behavior testable without rendering a browser page.
 * Only local reactions/settings are persisted; imported MAL data stays in memory.
 */
// API objects may arrive with different key order. Compare values so polling
// an unchanged account cannot discard a completed recommendation batch.
function sameData(a, b) {
  const stable = (value) =>
    JSON.stringify(value, (_key, item) =>
      item && typeof item === "object" && !Array.isArray(item)
        ? Object.fromEntries(
            Object.keys(item)
              .sort()
              .map((key) => [key, item[key]]),
          )
        : item,
    );
  return stable(a) === stable(b);
}

// Metadata enrichment is not a new vote. Guard Undo by the action identity,
// so a sanitized cloud snapshot cannot disable a still-valid local receipt.
function sameReaction(a, b) {
  return (
    !!a &&
    !!b &&
    a.action === b.action &&
    a.at === b.at &&
    a.anime?.id === b.anime?.id
  );
}

export function createAnimeStore({
  request = fetch,
  storage = browserLocalStorage(),
  browserBackup = createBrowserBackup(),
  staticMode = false,
  now = Date.now,
  diagnostics = createDiagnostics({ storage }),
  prepareMedia = prepareCardMedia,
  publicCatalog = typeof window === "undefined" ? null : publicCatalogPage,
} = {}) {
  // Serialize account writes without borrowing the feed's global busy state.
  let prefetchTimer = null;
  let prefetchRunning = false;
  let preparedDiscovery = [];
  let sessionGeneration = 0;
  let refillPending = null;
  let catalogNsfw = false;
  let candidateProvider = "tenrai";
  let candidateFilterKey = "";
  let mediaPrefetch = null;
  let startupStarted = null;
  let firstCardDisplayed = false;
  let watchlistSyncPending = null;
  let malRefreshPending = null;
  let pendingMalPlans = new Set();
  const detailRequests = new Map();
  let preferenceWrites = Promise.resolve();
  let preferenceVersion = 0;
  let preferencesUnsynced = false;
  let viewingPreferencesBefore = null;
  let pendingComparison = null;
  let state = {
    session: {},
    profile: null,
    list: [],
    reactions: {},
    lastReactionId: null,
    current: null,
    reason: "",
    discoveryLabel: "",
    detailReason: "",
    whyReasons: [],
    busy: true,
    ready: false,
    backendUnavailable: false,
    accountDataReady: false,
    discoveryLoading: false,
    discoveryProgress: null,
    discoveryStage: "Connecting to Anime Shuffle…",
    discoveryWork: "",
    discoveryStatus: "",
    recommendationsLoading: false,
    recommendationProgress: null,
    recommendationPicks: [],
    recommendationPool: [],
    recommendationsReady: false,
    recommendationError: "",
    recommendationPreferences: null,
    preview: true,
    canUndo: false,
    undoableIds: [],
    preferences: defaultPreferences(),
    onboardingComplete: false,
    settings: { autoAdd: false },
    syncError: "",
    storageError: "",
    malSyncProgress: null,
    malRefreshing: false,
    malListLoaded: false,
    malSyncError: "",
    message: "",
    watchlistSaving: false,
    watchlistNewIds: [],
    error: "",
  };
  let profileKey = "guest";
  let recommendationEvents = null;
  let skipUntil = {};
  let guestToken = null;
  let guestAnalyticsTimer = null;
  let guestAnalyticsWrite = Promise.resolve();
  let cloudSync = null;
  let pool = [],
    history = [],
    recent = [],
    skipped = new Set();
  const shuffleSeed = Math.floor(Math.random() * 4294967296);
  let prefetchRefills = 0;
  let offsets = { shuffle: 0, popular: 0, top: 0, season: 0 },
    sourceIndex = 0;
  let lastDiscoverySearch = null;
  let initialization;
  let lastAccountCheck = -Infinity;
  let accountRefresh = null,
    malWriteVersion = 0;
  const expandedSeeds = new Map();
  const details = new Map(),
    listeners = new Set();

  // Every published snapshot has a new identity, as React's subscription API requires.
  function update(patch) {
    state = {
      ...state,
      ...patch,
      ...(patch.busy === false
        ? { busyMessage: "", watchlistSaving: false }
        : {}),
    };
    listeners.forEach((listener) => listener());
  }
  const notify = (message) => update({ message });
  function activeSkips() {
    return new Set([
      ...skipped,
      ...Object.keys(activeSkipCooldowns(skipUntil, now())).map(Number),
    ]);
  }
  const rankingState = () => ({ ...state, skipped: activeSkips() });
  const recommendationRankingState = () => ({
    ...rankingState(),
    skipped: new Set([
      ...activeSkips(),
      ...(state.current ? [state.current.id] : []),
    ]),
  });
  const pendingReads = new Map();
  async function api(url, data) {
    if (staticMode)
      throw new Error("Accounts and MyAnimeList require the server version.");
    if (state.backendUnavailable) {
      const error = new Error("Anime Shuffle is temporarily unavailable.");
      error.code = "backend_unavailable";
      error.status = 503;
      throw error;
    }
    const read = data === undefined;
    // A list fetched before a write must never undo that write in local state.
    if (!read && url.startsWith("/api/plan")) malWriteVersion++;
    // Share identical reads; mutations are never deduplicated or automatically retried.
    if (read && pendingReads.has(url)) return pendingReads.get(url);
    const pending = (async () => {
      try {
        const { response, result } = await diagnostics.request(request, url, {
          method: read ? "GET" : "POST",
          headers: {
            ...(!state.session.account && validGuestToken(guestToken)
              ? { "X-AnimeShuffle-Guest": guestToken }
              : {}),
            ...(!read
              ? {
                  "Content-Type": "application/json",
                  "X-CSRF-Token": state.session.csrf,
                }
              : {}),
          },
          body: read ? undefined : JSON.stringify(data),
          // Bound writes too: a lost MAL response must not lock both feeds forever.
          // Mutations are never retried automatically because the server may have applied them.
          signal: AbortSignal.timeout(
            url.startsWith("/api/taste") ? 2500 : 45000,
          ),
        });
        if (!response.ok) {
          if (result.code === "backend_unavailable")
            update({ backendUnavailable: true });
          const error = new Error(result.error || "Request failed.");
          error.code = result.code;
          error.status = response.status;
          throw error;
        }
        return result;
      } catch (error) {
        if (["TimeoutError", "AbortError"].includes(error.name))
          throw new Error("This request took too long. Please try again.");
        throw error;
      }
    })();
    if (read) pendingReads.set(url, pending);
    try {
      return await pending;
    } finally {
      if (read) pendingReads.delete(url);
    }
  }
  // Awaiting an already-cached promise does not give the browser a paint opportunity.
  const yieldToBrowser = () => new Promise((resolve) => setTimeout(resolve, 0));
  let saveSequence = 0;
  let lastSavedAt = 0;
  // Serialize backup transactions, including writes caused by background account reads.
  let backupWrites = Promise.resolve();
  function scheduleGuestAnalytics() {
    if (
      staticMode ||
      profileKey !== "guest" ||
      !state.accountDataReady ||
      !state.session.guestAnalyticsEnabled ||
      !state.session.csrf
    )
      return;
    clearTimeout(guestAnalyticsTimer);
    const generation = sessionGeneration;
    guestAnalyticsTimer = setTimeout(() => {
      guestAnalyticsTimer = null;
      guestAnalyticsWrite = guestAnalyticsWrite
        .catch(() => {})
        .then(async () => {
          if (generation !== sessionGeneration || state.session.account) return;
          try {
            await api("/api/guest/state", guestAnalyticsSnapshot(state));
          } catch {
            /* Local saves and recommendations never depend on telemetry. */
          }
        });
    }, 1500);
    guestAnalyticsTimer.unref?.();
  }
  function persist(sync = true) {
    const sequence = ++saveSequence;
    const key = "anime-shuffle:" + profileKey;
    const snapshot = {
      reactions: state.reactions,
      skipUntil: activeSkipCooldowns(skipUntil, now()),
      settings: state.settings,
      ...(pendingMalPlans.size && state.profile?.id
        ? { malOwner: state.profile.id, pendingMalPlans: [...pendingMalPlans] }
        : {}),
      preferences: state.preferences,
      onboardingComplete: state.onboardingComplete,
      savedAt: (lastSavedAt = Math.max(Date.now(), lastSavedAt + 1)),
      ...(profileKey === "guest" && validGuestToken(guestToken)
        ? { guestAnalyticsToken: guestToken }
        : {}),
    };
    let localSaved = false;
    try {
      storage.setItem(key, JSON.stringify(snapshot));
      localSaved = true;
    } catch {
      /* IndexedDB can still persist when localStorage is full or blocked. */
    }
    if (sync) cloudSync?.queue(state);
    scheduleGuestAnalytics();
    const finish = (saved) => {
      if (sequence === saveSequence)
        update({
          storageError: saved
            ? ""
            : "Your latest changes could not be saved in this browser. Keep this tab open and retry saving before you leave.",
        });
    };
    if (!browserBackup) {
      finish(localSaved);
      return Promise.resolve(localSaved);
    }
    if (!localSaved)
      update({ storageError: "Saving your changes to browser storage…" });
    const pending = backupWrites.then(() => browserBackup.write(key, snapshot));
    backupWrites = pending.catch(() => {});
    return pending.then(
      () => {
        finish(true);
        return true;
      },
      () => {
        finish(localSaved);
        return localSaved;
      },
    );
  }
  async function loadLocal() {
    let stored = {};
    let localReadFailed = false;
    const key = "anime-shuffle:" + profileKey;
    try {
      stored = JSON.parse(storage.getItem(key) || "{}") || {};
    } catch {
      localReadFailed = true;
    }
    if (browserBackup) {
      try {
        await backupWrites;
        const backup = await browserBackup.read(key);
        if (backup && (!stored.savedAt || backup.savedAt > stored.savedAt))
          stored = backup;
      } catch {
        if (localReadFailed || !Object.keys(stored).length)
          update({
            storageError:
              "Saved browser progress could not be read. Reload before making new choices to avoid replacing it.",
          });
      }
    }
    lastSavedAt = Number(stored.savedAt) || 0;
    skipUntil = activeSkipCooldowns(stored.skipUntil, now());
    pendingMalPlans = new Set(
      state.profile?.id &&
        stored.malOwner === state.profile.id &&
        Array.isArray(stored.pendingMalPlans)
        ? stored.pendingMalPlans.filter(Number.isSafeInteger)
        : [],
    );
    if (profileKey === "guest") {
      guestToken = validGuestToken(stored.guestAnalyticsToken)
        ? stored.guestAnalyticsToken
        : globalThis.crypto.randomUUID().replaceAll("-", "");
    }
    update({
      reactions: stored.reactions || {},
      preferences: normalizePreferences(stored.preferences),
      onboardingComplete: stored.onboardingComplete === true,
      settings: {
        autoAdd: false,
        ...stored.settings,
      },
    });
  }
  // Loaded batches are immutable snapshots. Fresh list/account data affects the
  // next manual Refresh picks; current rows can be muted without changing order.
  function undoState() {
    return {
      canUndo: history.length > 0,
      undoableIds: [
        ...new Set(
          history
            .filter(
              (entry) =>
                !entry.skip &&
                sameReaction(state.reactions[entry.anime.id], entry.after),
            )
            .map((entry) => entry.anime.id),
        ),
      ],
    };
  }
  async function readList() {
    const finishTiming = diagnostics.start("history_sync");
    const writeVersion = malWriteVersion;
    const session = state.session;
    try {
      let imported = [],
        offset = 0;
      do {
        const page = await api("/api/list?offset=" + offset);
        imported.push(...page.data);
        if (!state.current && state.busy)
          update({
            discoveryStage: "Checking your MyAnimeList…",
            discoveryWork: `${imported.length} list entries checked`,
          });
        offset = page.nextOffset;
        if (imported.length >= 10000 && offset !== null) {
          notify("Loaded the first 10,000 MAL entries.");
          break;
        }
      } while (offset !== null);
      // Publish the complete snapshot only after every page succeeds. Unchanged
      // lists should not discard an already calculated recommendation queue.
      const canonical = (items) =>
        JSON.stringify([...items].sort((a, b) => a.id - b.id));
      if (session !== state.session || writeVersion !== malWriteVersion) return;
      const changed = canonical(imported) !== canonical(state.list);
      if (changed || !state.malListLoaded)
        update({ malListLoaded: true, ...(changed && { list: imported }) });
    } finally {
      finishTiming();
    }
  }
  // Share verified public details across both feeds, with a bounded freshness window.
  function animeDetails(id) {
    if (detailRequests.has(id)) return detailRequests.get(id);
    const pending = fetchAnimeDetails(id).finally(() => {
      if (detailRequests.get(id) === pending) detailRequests.delete(id);
    });
    detailRequests.set(id, pending);
    return pending;
  }
  async function fetchAnimeDetails(id) {
    const generation = sessionGeneration;
    const cached = details.get(id);
    if (cached?.expires > Date.now()) return cached.anime;
    const anime = {
      ...(pool.find((a) => a.id === id) || {}),
      ...(await api("/api/anime/" + id)),
    };
    if (generation !== sessionGeneration) throw new Error("Session changed.");
    if (details.size >= 250) details.delete(details.keys().next().value);
    details.set(id, { anime, expires: Date.now() + 1800000 });
    writeCatalogCache(storage, [...details.values()]);
    // Keep prequels and ratings in the pool, not only in the detail cache.
    mergePool(anime);
    return anime;
  }
  function warmPreview(anime, priority = "high") {
    if (!state.preview && typeof window !== "undefined" && anime)
      void prepareMedia(anime, { priority }).catch(() => {});
  }
  let tasteCheckedAt = 0;
  async function refreshTasteMetadata(force = false) {
    const generation = sessionGeneration;
    if (state.preview || (!force && Date.now() - tasteCheckedAt < 300000))
      return;
    // Enrich both liked and disliked examples; broad MAL lists must not crowd out
    // explicit reactions or highly informative personal ratings.
    const records = [
      ...buildTaste(
        state.reactions,
        state.list,
        state.preferences,
        pool,
        false,
      ).records.values(),
    ].sort(
      (a, b) =>
        Math.max(Math.abs(b.enjoyment), Math.abs(b.interest)) -
          Math.max(Math.abs(a.enjoyment), Math.abs(a.interest)) ||
        a.anime.id - b.anime.id,
    );
    const groups = [
      records.filter((r) => r.enjoyment > 0.4),
      records.filter((r) => r.enjoyment < 0 || r.interest < 0),
      records.filter(
        (r) => r.enjoyment >= 0 && r.enjoyment <= 0.4 && r.interest >= 0,
      ),
    ];
    const history = [];
    for (
      let index = 0;
      history.length < 50 && groups.some((group) => group[index]);
      index++
    )
      for (const group of groups)
        if (group[index] && history.length < 50)
          history.push(group[index].anime);
    const all = [...history, ...pool];
    const ids = [...new Set(all.map((a) => a?.id).filter(Boolean))].slice(
      0,
      150,
    );
    if (!ids.length) return;
    tasteCheckedAt = Date.now();
    try {
      // Snapshot only: never wait for review fetches, poll, or repaint a loaded batch.
      const data = await api("/api/taste?ids=" + ids.join(","));
      if (generation !== sessionGeneration) return;
      diagnostics.record?.({
        operation: "taste_enrichment",
        ...data.enrichment,
        requested: ids.length,
        returnedProfiles: Object.keys(data.profiles || {}).length,
        returnedWithTraits: Object.values(data.profiles || {}).filter(
          (p) => p.traits?.length,
        ).length,
      });
      for (const a of all) {
        if (!a || !ids.includes(a.id)) continue;
        const enriched = {
          ...a,
          ...(pool.find((item) => item.id === a.id) || {}),
          reviewTaste: data.profiles?.[a.id] || a.reviewTaste,
          researchTaste: data.research
            ? data.research[a.id] || null
            : a.researchTaste,
          episodeTaste: data.episodes?.[a.id] || a.episodeTaste,
          communityTaste: data.community?.[a.id] || [],
          semanticTaste: data.semantic?.[a.id] || a.semanticTaste,
        };
        mergePool(enriched);
        if (details.has(a.id))
          details.set(a.id, { ...details.get(a.id), anime: enriched });
      }
    } catch {
      /* Optional enrichment must never interrupt discovery. */
    }
  }
  function mergePool(anime) {
    const index = pool.findIndex((a) => a.id === anime.id);
    if (index < 0) pool.push(anime);
    else pool[index] = anime;
  }
  /** Add a bounded set of candidates beyond ranking pages, using only positive taste seeds. */
  async function expandFromTaste(seedLimit = 4, candidateLimit = 12) {
    const generation = sessionGeneration;
    if (state.preview) return;
    const known = new Set([
      ...state.list.map((a) => a.id),
      ...Object.keys(state.reactions).map(Number),
      ...state.preferences.favoriteAnime.map((a) => a.id),
    ]);
    const seeds = recommendationSeeds(
      state.reactions,
      state.list,
      state.preferences,
    )
      .filter((a) => (expandedSeeds.get(a.id) || 0) < Date.now() - 1800000)
      .slice(0, seedLimit);
    const queues = [];
    const fatal = (error) => [401, 429, 502, 503, 504].includes(error.status);
    for (const seed of seeds) {
      if (generation !== sessionGeneration) return;
      try {
        const full = await animeDetails(seed.id);
        if (generation !== sessionGeneration) return;
        mergePool(full);
        expandedSeeds.set(seed.id, Date.now());
        queues.push(
          [
            ...new Set([
              ...(full.sequels || []),
              ...(full.recommendations || []),
              ...(full.communityTaste || [])
                .filter((n) => n.affinity > 0 && n.support >= 5)
                .map((n) => n.id),
            ]),
          ].filter(
            (id) =>
              Number.isSafeInteger(id) &&
              id > 0 &&
              id <= 10000000 &&
              !known.has(id) &&
              !pool.some((a) => a.id === id),
          ),
        );
      } catch (error) {
        if (fatal(error)) throw error;
      }
    }
    const attempted = new Set();
    while (attempted.size < candidateLimit && queues.some((q) => q.length)) {
      for (const queue of queues) {
        if (generation !== sessionGeneration) return;
        const id = queue.shift();
        if (!id || attempted.has(id) || attempted.size >= candidateLimit)
          continue;
        attempted.add(id);
        try {
          mergePool(await animeDetails(id));
        } catch (error) {
          if (fatal(error)) throw error;
        }
      }
    }
  }

  // Send public filters only, never account history or the selected favorite titles.
  function catalogPreferences() {
    const p = state.preferences;
    return {
      favoriteGenres: p.favoriteGenres,
      restrictGenres: p.restrictGenres,
      requiredCategories: p.requiredCategories,
      requiredThemes: p.requiredThemes,
      preferredNodes: p.restrictNodes ? p.preferredNodes : [],
      restrictNodes: p.restrictNodes,
      formats: p.formats,
      finishedOnly: p.finishedOnly,
      scoreMin: p.scoreMin,
      scoreMax: p.scoreMax,
      includeNsfw: p.includeNsfw,
      childrenTitles: p.childrenTitles,
    };
  }
  function refill() {
    if (refillPending) return refillPending;
    const pending = refillPage().finally(() => {
      if (refillPending === pending) refillPending = null;
    });
    refillPending = pending;
    return pending;
  }
  async function refillPage() {
    const generation = sessionGeneration;
    if (state.preview) return false;
    const filters = JSON.stringify(catalogPreferences());
    const includeNsfw = state.preferences.includeNsfw === true;
    // MAL pagination changes with this filter; restart cursors when switching modes.
    if (catalogNsfw !== includeNsfw || candidateFilterKey !== filters) {
      offsets = {
        shuffle: candidateProvider === "tenrai" ? 0 : null,
        popular: 0,
        top: 0,
        season: 0,
      };
      sourceIndex = 0;
      catalogNsfw = includeNsfw;
      candidateFilterKey = filters;
    }
    const sources =
      candidateProvider === "tenrai"
        ? ["shuffle", "popular", "shuffle", "top", "shuffle"]
        : ["popular", "top", "season"];
    for (let n = 0; n < sources.length; n++) {
      const source = sources[sourceIndex % sources.length];
      if (offsets[source] === null) {
        sourceIndex++;
        continue;
      }
      const offset = offsets[source];
      let page;
      try {
        const url = `/api/catalog?source=${source}&offset=${offset}${source === "shuffle" ? "&seed=" + shuffleSeed : ""}${candidateProvider === "tenrai" ? "&provider=tenrai&preferences=" + encodeURIComponent(filters) : includeNsfw ? "&nsfw=true" : ""}`;
        const finishCatalog = diagnostics.start("catalog_wait");
        try {
          page = await loadCatalogPage(url, api, {
            publicPage: candidateProvider === "tenrai" ? publicCatalog : null,
            onSource: (transport) => diagnostics.record?.({
              operation: "catalog_transport", transport,
            }),
          });
        } finally { finishCatalog(); }
      } catch (error) {
        if (generation !== sessionGeneration) return false;
        if (candidateProvider !== "tenrai") throw error;
        // Keep provider cursors separate: a Tenrai page is not a MAL offset.
        candidateProvider = "mal";
        offsets = {
          shuffle: candidateProvider === "tenrai" ? 0 : null,
          popular: 0,
          top: 0,
          season: 0,
        };
        sourceIndex = 0;
        diagnostics.record?.({
          operation: "catalog_fallback",
          provider: "mal",
        });
        return refillPage();
      }
      if (generation !== sessionGeneration) return false;
      if (filters !== JSON.stringify(catalogPreferences())) return true;
      // Follow MAL pagination beyond the old 5,000-title cutoff. Reject a stuck
      // cursor instead of repeatedly downloading the same page.
      if (
        page.nextOffset != null &&
        (!Number.isSafeInteger(page.nextOffset) ||
          page.nextOffset <= offset ||
          page.nextOffset > 1000000)
      )
        throw new Error(
          "The anime catalog returned an invalid next page. Please try again later.",
        );
      offsets[source] = page.nextOffset ?? null;
      if (candidateProvider === "tenrai") offsets.season = null;
      sourceIndex++;
      const before = pool.length;
      const ids = new Set(pool.map((anime) => anime.id));
      let verifiedAdded = false;
      for (const anime of page.data) {
        const expires = Math.min(
          Number(anime.detailsVerifiedUntil) || 0,
          Date.now() + 1800000,
        );
        if (expires > Date.now()) {
          if (details.size >= 250 && !details.has(anime.id))
            details.delete(details.keys().next().value);
          details.set(anime.id, { anime, expires });
          mergePool(anime);
          ids.add(anime.id);
          verifiedAdded = true;
        } else if (!ids.has(anime.id)) {
          ids.add(anime.id);
          pool.push(anime);
        }
      }
      if (verifiedAdded) writeCatalogCache(storage, [...details.values()]);
      diagnostics.record?.({
        operation: "catalog_page",
        source,
        provider: page.provider || candidateProvider,
        cacheHit: page.cacheHit === true,
        offset,
        returned: page.data.length,
        added: pool.length - before,
        nextOffset: offsets[source],
      });
      return true;
    }
    return false;
  }
  /** Fetch details before displaying a candidate so prerequisite filtering is accurate. */
  async function next() {
    const finishTiming = diagnostics.start("discovery_total");
    const search = {
      pagesLoaded: 0,
      detailChecks: 0,
      rankingPasses: 0,
      rejectedAfterDetails: 0,
      outcome: "searching",
    };
    lastDiscoverySearch = search;
    // Cached, verified picks can advance without ever entering the loading UI.
    if (pool.length) {
      const readyIds = new Set(
        [...details]
          .filter(([, e]) => e.expires > Date.now())
          .map(([id]) => id),
      );
      // Look-ahead draws from the same taste-weighted random sampler. Reuse
      // that draw instead of randomly selecting a different, cold title again.
      const prepared = preparedDiscovery.find(
        (entry) =>
          entry.preferences === JSON.stringify(state.preferences) &&
          readyIds.has(entry.id) &&
          entry.id !== state.current?.id &&
          pool.some(
            (a) =>
              a.id === entry.id &&
              isEligible(
                a,
                state.reactions,
                state.list,
                activeSkips(),
                false,
                state.preferences,
              ),
          ),
      );
      if (prepared)
        preparedDiscovery = preparedDiscovery.filter(
          (entry) => entry.id !== prepared.id,
        );
      const pick = prepared
        ? chooseNext(
            pool.filter((a) => a.id === prepared.id),
            { ...rankingState(), recent },
          )
        : state.preview || readyIds.size
          ? chooseNext(pool, { ...rankingState(), recent, readyIds })
          : null;
      if (pick && (state.preview || readyIds.has(pick.anime.id))) {
        update({
          current: pick.anime,
          reason: pick.reason,
          discoveryLabel: pick.discoveryLabel,
          detailReason: pick.detailReason,
          whyReasons: pick.whyReasons,
          busy: false,
          discoveryLoading: false,
          discoveryProgress: null,
          error: "",
          discoveryStatus: "",
          canUndo: history.length > 0,
        });
        search.outcome = "cache_hit";
        diagnostics.record?.({
          operation: "discovery_search",
          ...search,
          poolSize: pool.length,
        });
        finishTiming();
        schedulePrefetch();
        return;
      }
    }
    update({
      busy: true,
      error: "",
      discoveryLoading: true,
      discoveryStage: "Finding a match…",
      discoveryWork: "",
      discoveryStatus: "",
      discoveryProgress: null,
    });
    try {
      await yieldToBrowser();
      // Optional enrichment and neighbor expansion run after the card is visible.
      // A first card needs catalog metadata and verification, not a completed enrichment pass.
      // Page reads and detail checks have separate budgets. Filtered/duplicate
      // pages do not spend candidate checks. Keep a time bound for slow upstreams.
      const searchStarted = performance.now();
      let batch = [];
      const checked = activeSkips();
      for (
        let attempt = 0;
        search.detailChecks < 100 && performance.now() - searchStarted < 30000;
        attempt++
      ) {
        if (attempt && attempt % 6 === 0) await yieldToBrowser();
        const finishRank = diagnostics.start("discovery_rank");
        const readyIds = new Set(
          pool
            .filter(
              (a) =>
                a.id !== state.current?.id &&
                details.get(a.id)?.expires > Date.now(),
            )
            .map((a) => a.id),
        );
        if (!batch.length) {
          batch = chooseNextBatch(pool, {
            ...state,
            skipped: checked,
            recent,
            readyIds,
          });
          if (batch.length) search.rankingPasses++;
        }
        const pick = batch.shift();
        finishRank();
        if (!pick) {
          update({
            discoveryStage: "Finding matching anime…",
            discoveryProgress: null,
            discoveryWork: `${search.pagesLoaded} ${search.pagesLoaded === 1 ? "page" : "pages"} searched · ${search.detailChecks} ${search.detailChecks === 1 ? "candidate" : "candidates"} checked`,
          });
          if (search.pagesLoaded < 30 && (await refill())) {
            search.pagesLoaded++;
            continue;
          }
          search.outcome =
            state.preview ||
            Object.values(offsets).every((offset) => offset === null)
              ? "sources_exhausted"
              : "search_paused";
          break;
        }
        const reportChecks = () =>
          update({
            discoveryStage: "Checking matches…",
            discoveryWork: `${search.detailChecks} candidates checked · ${search.rejectedAfterDetails} excluded by your history or filters`,
            discoveryProgress: null,
          });
        reportChecks();
        checked.add(pick.anime.id);
        let anime = pick.anime;
        warmPreview(anime);
        if (!state.preview) {
          try {
            anime = await animeDetails(anime.id);
            search.detailChecks++;
            reportChecks();
          } catch (error) {
            if (error.status !== 404) throw error;
            search.detailChecks++;
            reportChecks();
            skipped.add(anime.id); // Deleted MAL entries cannot be displayed.
            search.rejectedAfterDetails++;
            continue;
          }
          if (
            !isEligible(
              anime,
              state.reactions,
              state.list,
              activeSkips(),
              false,
              state.preferences,
            )
          ) {
            // Updated pool metadata makes this ineligible until the user's
            // preferences/history change. This is not a permanent user skip.
            search.rejectedAfterDetails++;
            continue;
          }
        }
        search.outcome = "found";
        update({
          current: anime,
          discoveryLabel: pick.discoveryLabel,
          detailReason: pick.detailReason,
          whyReasons: pick.whyReasons,
          reason: state.preview
            ? pick.reason.replace("of 8", "of 7")
            : pick.reason,
        });
        schedulePrefetch();
        return;
      }
      if (search.outcome === "searching") search.outcome = "search_paused";
      update({
        current: null,
        discoveryStatus:
          search.outcome === "sources_exhausted" ? "exhausted" : "paused",
      });
    } catch (error) {
      search.outcome = "request_failed";
      // Never keep a reacted card visible as if it were a new recommendation.
      update({ current: null, error: error.message });
    } finally {
      diagnostics.record?.({
        operation: "discovery_search",
        ...search,
        poolSize: pool.length,
      });
      finishTiming();
      update({
        busy: false,
        canUndo: history.length > 0,
        discoveryLoading: false,
        discoveryProgress: null,
      });
    }
  }
  function schedulePrefetch() {
    if (state.preview || !state.current) return;
    // Headless store consumers have no image decoder or rendered media gate.
    // Injected preparation remains available to exercise readiness in tests.
    if (typeof window === "undefined" && prepareMedia === prepareCardMedia) {
      queuePrefetch();
      return;
    }
    const anime = state.current, generation = sessionGeneration;
    if (mediaPrefetch?.anime === anime) return;
    const waiting = { anime };
    mediaPrefetch = waiting;
    const started = performance.now();
    void prepareMedia(anime).then((entry) => {
      if (generation !== sessionGeneration || mediaPrefetch !== waiting || state.current !== anime) return;
      diagnostics.record?.({
        operation: "discovery_media",
        elapsedMs: Math.round(performance.now() - started),
        artworkMs: entry?.artworkMs,
        previewMs: entry?.previewMs,
        artworkFallback: !entry?.artwork?.source,
        previewFallback: entry?.preview?.fallback === true,
      });
      // The current card's gate settles before any speculative metadata/media
      // requests or another ranking pass can compete for network or CPU time.
      queuePrefetch();
    }).catch(() => {});
  }
  function queuePrefetch() {
    if (state.preview || prefetchTimer || prefetchRunning) return;
    const generation = sessionGeneration;
    prefetchTimer = setTimeout(async () => {
      prefetchTimer = null;
      if (
        generation !== sessionGeneration ||
        state.recommendationsLoading ||
        state.busy
      )
        return;
      prefetchRunning = true;
      try {
        const candidates = chooseNextBatch(
          pool.filter(
            (a) =>
              a.id !== state.current?.id &&
              !preparedDiscovery.some((entry) => entry.id === a.id),
          ),
          { ...rankingState(), recent, limit: 3 },
        );
        const preferences = JSON.stringify(state.preferences);
        for (const { anime } of candidates) {
          if (
            generation !== sessionGeneration ||
            state.busy ||
            state.recommendationsLoading
          )
            break;
          warmPreview(anime, "low");
          await animeDetails(anime.id);
          if (
            generation === sessionGeneration &&
            preferences === JSON.stringify(state.preferences)
          )
            preparedDiscovery = [
              ...preparedDiscovery,
              { id: anime.id, preferences },
            ].slice(-6);
        }
        if (
          generation === sessionGeneration &&
          !state.busy &&
          !state.recommendationsLoading
        ) {
          // Prepare the next random cards before a potentially cold catalog page.
          // Continue broad catalog exploration after the look-ahead is ready.
          if (++prefetchRefills % 3 === 1 && pool.length < 3000) await refill();
          await refreshTasteMetadata();
          if (
            Object.keys(state.reactions).length > 0 ||
            state.preferences.favoriteAnime.length ||
            state.list.length
          )
            await expandFromTaste(1, 2);
        }
      } catch {
        /* Look-ahead is optional; a real selection can retry normally. */
      } finally {
        prefetchRunning = false;
      }
    }, 80);
    prefetchTimer.unref?.();
  }
  function syncComparisonPreferences() {
    const preferences = state.preferences;
    const accountId = state.session.account?.id;
    if (!accountId) return;
    const generation = sessionGeneration;
    const version = ++preferenceVersion;
    preferencesUnsynced = true;
    preferenceWrites = preferenceWrites.catch(() => {}).then(async () => {
      if (generation !== sessionGeneration) return;
      await api("/api/account/preferences", { preferences });
      if (generation === sessionGeneration && version === preferenceVersion) preferencesUnsynced = false;
    }).catch(error => {
      if (generation === sessionGeneration) notify("Comparison saved on this device, but account sync failed. " + error.message);
    });
  }
  function commitComparison(entry) {
    const draft = pendingComparison;
    pendingComparison = null;
    if (!draft || draft.animeId !== entry.anime.id || draft.generation !== sessionGeneration) return;
    entry.comparisonsBefore = state.preferences.comparisons || [];
    const preferences = normalizePreferences({ ...state.preferences, comparisons: [...entry.comparisonsBefore, ...draft.entries] });
    entry.comparisonsAfter = preferences.comparisons;
    update({ preferences });
    syncComparisonPreferences();
  }
  function recordHistory(entry) {
    history.push(entry);
    history = history.slice(-30);
    update(undoState());
  }
  /**
   * Four independent actions, not two combined ratings.
   * Good/Bad mean already seen. Would watch also saves to a linked MAL list.
   */
  async function react(action, target = null) {
    const anime = target || state.current;
    if (!anime || !REACTIONS.includes(action)) return;
    if (state.busy) {
      notify(
        "Your choice has not been saved yet. Please wait for loading to finish, then choose again.",
      );
      return;
    }
    // A tab switch can happen before freshness checks complete. Never accept a
    // second vote for a title already selected or present on the connected list.
    if (state.reactions[anime.id] || state.list.some((a) => a.id === anime.id))
      return;
    if (
      target &&
      (state.reactions[target.id] ||
        state.list.some((a) => a.id === target.id) ||
        !state.recommendationPool.some((a) => a.id === target.id))
    )
      return;
    // This also guards keyboard commands and direct store calls.
    if (["good", "bad"].includes(action) && isUnreleased(anime)) {
      notify("This anime has not aired yet. Save it to watch later instead.");
      return;
    }
    update({
      busy: true,
      watchlistSaving: action === "watch",
      busyMessage: action === "watch" ? "" : "Saving your choice…",
      ...(action === "watch" ? { message: "" } : {}),
    });
    const entry = {
      anime,
      before: state.reactions[anime.id],
      reason: state.reason,
      discoveryLabel: state.discoveryLabel,
      detailReason: state.detailReason,
      whyReasons: state.whyReasons,
      receipt: null,
      fromRecommendations: !!target,
    };
    update({
      reactions: {
        ...state.reactions,
        [anime.id]: { action, anime, at: Date.now() },
      },
    });
    update({
      lastReactionId: anime.id,
      ...(action === "watch"
        ? {
            watchlistNewIds: [...new Set([...state.watchlistNewIds, anime.id])],
          }
        : {}),
    });
    recommendationEvents?.record(anime.id, action, {
      surface: target ? "recommendations" : "discover",
    });
    if (!target) commitComparison(entry);
    entry.after = state.reactions[anime.id];
    const saveToLinkedMal =
      action === "watch" && state.session.connected && !state.preview;
    if (saveToLinkedMal) pendingMalPlans.add(anime.id);
    await persist();
    try {
      if (saveToLinkedMal) {
        update({ malSyncError: "" });
        const result = await addToMal(anime);
        entry.receipt = result.receipt;
      } else if (action !== "watch") {
        notify(
          {
            good: "Liked. We’ll learn from that.",
            bad: "Got it. Fewer picks like this.",
            nope: "Passed. We’ll learn from that.",
          }[action],
        );
      }
    } catch (error) {
      update({
        malSyncError:
          "Your site watchlist is saved, but MAL sync stopped. " +
          error.message,
      });
    }
    recordHistory(entry);
    recent = [...recent, anime].slice(-10);
    // Voting on a shortlist must not fetch another Discover card or rebuild it.
    if (target) update({ busy: false });
    else await next();
  }
  async function addToMal(anime) {
    const generation = sessionGeneration;
    const result = await api("/api/plan", { id: anime.id });
    if (generation !== sessionGeneration)
      throw new Error("Account changed during watchlist sync.");
    const existing = state.list.find((entry) => entry.id === anime.id);
    update({
      list: [
        ...state.list.filter((a) => a.id !== anime.id),
        {
          ...anime,
          ...existing,
          listStatus: {
            score: 0,
            ...existing?.listStatus,
            status: result.status || "plan_to_watch",
          },
        },
      ],
    });
    if (pendingMalPlans.delete(anime.id)) void persist(false);
    return result;
  }
  // Bulk transfers are optional. Explicit Would watch saves can always be retried.
  // The server checks current MAL status before creating each plan.
  function syncWatchlistToMal(refresh = true, includeExisting = true) {
    if (watchlistSyncPending) return watchlistSyncPending;
    const pending = runWatchlistSync(refresh, includeExisting).finally(() => {
      if (watchlistSyncPending === pending) watchlistSyncPending = null;
    });
    watchlistSyncPending = pending;
    return pending;
  }
  async function runWatchlistSync(refresh, includeExisting) {
    if (!state.session.connected || state.preview) return;
    const generation = sessionGeneration;
    update({ malSyncError: "" });
    try {
      if (refresh) await readList();
      if (generation !== sessionGeneration) return;
      const missing = missingMalPlans(state.reactions, state.list);
      const missingIds = new Set(missing.map(({ anime }) => anime.id));
      const queued = [...pendingMalPlans].filter((id) => missingIds.has(id));
      if (queued.length !== pendingMalPlans.size) {
        pendingMalPlans = new Set(queued);
        void persist(false);
      }
      const entries = includeExisting
        ? missing
        : missing.filter(({ anime }) => pendingMalPlans.has(anime.id));
      if (!entries.length) return;
      let done = 0;
      update({ malSyncProgress: { done, total: entries.length } });
      for (const { anime } of entries) {
        if (generation !== sessionGeneration) return;
        // A save may have been removed while an earlier upload was pending.
        if (state.reactions[anime.id]?.action !== "watch") continue;
        const result = await addToMal(anime);
        const entry = history.findLast(
          (choice) =>
            choice.anime.id === anime.id &&
            sameReaction(choice.after, state.reactions[anime.id]),
        );
        if (entry && result.receipt) entry.receipt = result.receipt;
        update({ malSyncProgress: { done: ++done, total: entries.length } });
      }
    } catch (error) {
      if (generation !== sessionGeneration) return;
      update({
        malSyncError:
          "Your site watchlist is saved, but MAL sync stopped. " +
          error.message,
      });
    } finally {
      if (generation === sessionGeneration) update({ malSyncProgress: null });
    }
  }
  /** Server receipts authorize Undo only for entries created by this session. */
  async function undo(id = null) {
    if (state.busy) return;
    pendingComparison = null;
    if (!history.length) return;
    // React click events are not IDs. Targeted Undo never pops another row’s vote.
    const targeted = Number.isInteger(id);
    const index = targeted
      ? history.findLastIndex(
          (entry) =>
            !entry.skip &&
            entry.anime.id === id &&
            sameReaction(state.reactions[id], entry.after),
        )
      : history.length - 1;
    if (index < 0) return;
    const entry = history[index];
    if (
      !entry.skip &&
      !sameReaction(state.reactions[entry.anime.id], entry.after)
    ) {
      notify(
        "This reaction changed on another device. Refresh your account before undoing it.",
      );
      return;
    }
    update({ busy: true, busyMessage: "Undoing your choice…" });
    if (watchlistSyncPending) await watchlistSyncPending;
    history.splice(index, 1);
    let message = entry.skip ? "Skip undone." : "Reaction undone.";
    if (entry.receipt) {
      try {
        await api("/api/plan/undo", { receipt: entry.receipt });
        update({ list: state.list.filter((a) => a.id !== entry.anime.id) });
        message = "Reaction and MAL addition undone.";
      } catch (error) {
        message = "Local reaction undone. " + error.message;
      }
    }
    if (entry.comparisonsBefore && sameData(state.preferences.comparisons, entry.comparisonsAfter)) {
      update({ preferences: normalizePreferences({ ...state.preferences, comparisons: entry.comparisonsBefore }) });
      syncComparisonPreferences();
    }
    recommendationEvents?.record(entry.anime.id, "undo");
    const reactions = { ...state.reactions };
    if (entry.skip) {
      delete skipUntil[entry.anime.id];
      skipped.delete(entry.anime.id);
    } else if (entry.before) reactions[entry.anime.id] = entry.before;
    else delete reactions[entry.anime.id];
    if (!entry.skip) pendingMalPlans.delete(entry.anime.id);
    recent = recent.filter((a) => a.id !== entry.anime.id);
    update({
      reactions,
      ...(!targeted && !entry.fromRecommendations
        ? {
            current: entry.anime,
            reason: entry.reason,
            discoveryLabel: entry.discoveryLabel || "",
            detailReason: entry.detailReason,
            whyReasons: entry.whyReasons || [],
          }
        : {}),
      error: "",
      busy: false,
      canUndo: history.length > 0,
    });
    update(undoState());
    persist();
    notify(message);
  }
  async function skip() {
    if (state.busy || !state.current) return;
    const entry = {
      anime: state.current,
      reason: state.reason,
      discoveryLabel: state.discoveryLabel,
      detailReason: state.detailReason,
      whyReasons: state.whyReasons,
      skip: true,
    };
    commitComparison(entry);
    recordHistory(entry);
    const id = state.current.id;
    recommendationEvents?.record(id, "skip", { surface: "discover" });
    skipUntil = {
      ...activeSkipCooldowns(skipUntil, now()),
      [id]: now() + SKIP_COOLDOWN_MS,
    };
    // Save immediately, before fetching the next card or leaving the page.
    void persist();
    recent = [...recent, state.current].slice(-10);
    await next();
  }
  /** Existing-account login stays isolated; only explicit registration migrates this guest. */
  async function adoptSession(session, guest = null) {
    sessionGeneration++;
    recommendationEvents?.dispose();
    recommendationEvents = null;
    clearTimeout(guestAnalyticsTimer);
    guestAnalyticsTimer = null;
    candidateProvider = "tenrai";
    candidateFilterKey = "";
    clearTimeout(prefetchTimer);
    prefetchTimer = null;
    preparedDiscovery = [];
    mediaPrefetch = null;
    if (state.ready || startupStarted === null) startupStarted = performance.now();
    firstCardDisplayed = false;
    refillPending = null;
    watchlistSyncPending = null;
    malRefreshPending = null;
    pendingMalPlans.clear();
    preferenceVersion++;
    preferencesUnsynced = false;
    viewingPreferencesBefore = null;
    lastAccountCheck = -Infinity;
    cloudSync?.dispose();
    cloudSync = null;
    update({
      accountDataReady: false,
      syncError: "",
      malSyncError: "",
      malSyncProgress: null,
      malRefreshing: false,
      malListLoaded: false,
    });
    history = [];
    expandedSeeds.clear();
    details.clear();
    detailRequests.clear();
    tasteCheckedAt = 0;
    recent = [];
    skipped = new Set();
    skipUntil = {};
    offsets = {
      shuffle: candidateProvider === "tenrai" ? 0 : null,
      popular: 0,
      top: 0,
      season: 0,
    };
    sourceIndex = 0;
    update({
      session,
      profile: null,
      list: [],
      current: null,
      recommendationPicks: [],
      recommendationPool: [],
      recommendationsReady: false,
      recommendationsLoading: false,
      recommendationError: "",
      reactions: {},
      lastReactionId: null,
      watchlistNewIds: [],
      canUndo: false,
      undoableIds: [],
      preview: !session.configured,
      busy: true,
    });
    pool = state.preview ? [...demo] : [];
    if (!state.preview)
      for (const entry of readCatalogCache(storage)) {
        details.set(entry.anime.id, entry);
        mergePool(entry.anime);
      }
    profileKey =
      session.account?.provider === "local"
        ? session.account.id
        : session.account?.provider === "mal"
          ? session.account.id.slice(4)
          : "guest";
    let listWarmup = null;
    if (session.connected) {
      update({
        discoveryStage: "Connecting to MyAnimeList…",
        discoveryWork: "",
      });
      try {
        const profile =
          session.account?.provider === "mal" &&
          /^mal:\d+$/.test(session.account.id)
            ? {
                id: Number(session.account.id.slice(4)),
                name: session.account.name,
              }
            : await api("/api/profile");
        if (!session.account) profileKey = String(profile.id);
        update({ profile });
        // Account state and the MAL list are independent reads. Keep both off
        // each other’s critical path, but complete both before choosing a card.
        listWarmup = readList().catch((error) => {
          notify(error.message);
        });
      } catch (error) {
        update({ session: { ...session, connected: false }, list: [] });
        notify(error.message);
      }
    }
    await loadLocal();
    if (session.account)
      update({
        preferences: normalizePreferences(session.preferences),
        onboardingComplete: session.onboardingComplete === true,
      });
    // Account preferences (or restored guest preferences) are known now.
    // Starting earlier fetches the default filter set and discards its result.
    // Still overlap catalog work with complete account/MAL history restoration.
    const catalogWarmup =
      !state.preview && !pool.length && state.onboardingComplete
        ? refill().catch(() => false)
        : null;
    if (session.cloudSync && session.account) {
      cloudSync = createCloudSync({
        api,
        storage,
        key: "anime-shuffle:" + profileKey + ":pending-sync",
        onRemote(remote) {
          const preferences = preferencesUnsynced
            ? state.preferences
            : normalizePreferences(remote.preferences);
          const reactionsChanged = !sameData(state.reactions, remote.reactions);
          const preferencesChanged = !sameData(state.preferences, preferences);
          update({
            reactions: reactionsChanged ? remote.reactions : state.reactions,
            settings: sameData(state.settings, remote.settings)
              ? state.settings
              : remote.settings,
            preferences: preferencesChanged ? preferences : state.preferences,
            onboardingComplete: remote.onboardingComplete,
          });
          update(undoState());
          persist(false);
        },
        onStatus(syncError) {
          update({ syncError });
        },
      });
      try {
        update({
          discoveryStage: "Syncing your saved choices…",
          discoveryWork: "",
        });
        const finishSync = diagnostics.start("account_sync");
        try { await cloudSync.initialize(); }
        finally { finishSync(); }
      } catch (error) {
        update({ syncError: "Account sync is unavailable. " + error.message });
      }
    }
    if (guest && session.account?.provider === "local") {
      // Account conflicts win; preserve the guest backup until the account outbox is safe.
      update({
        reactions: { ...guest.reactions, ...state.reactions },
        settings: { ...state.settings, ...guest.settings, autoAdd: false },
      });
      skipUntil = { ...guest.skipUntil, ...skipUntil };
      await persist();
      try {
        await cloudSync?.flush();
      } catch {
        /* The account-scoped outbox retries on reconnect. */
      }
    }
    if (listWarmup) await listWarmup;
    // Counts become visible only after local, account and MAL data are combined.
    update({ accountDataReady: true, ready: true });
    recommendationEvents = createRecommendationEvents({
      storage,
      key: "anime-shuffle:" + profileKey + ":recommendation-events",
      api,
      now,
      canSync: () => !!state.session.account && !staticMode && !state.preview,
    });
    if (profileKey === "guest") await persist(false);
    if (catalogWarmup) {
      update({
        discoveryStage: "Loading the anime catalog…",
        discoveryWork: "",
      });
      await catalogWarmup;
    }
    // Onboarding precedes discovery, including for authenticated first-time visitors.
    if (state.onboardingComplete) await next();
    else update({ busy: false });
    // Saved watchlist uploads do not have to finish before a verified discovery card appears.
    if (state.settings.autoAdd && state.session.connected)
      void syncWatchlistToMal(false);
  }
  /** Idempotent initialization also handles React StrictMode's repeated effects. */
  function initialize() {
    if (initialization) return initialization;
    startupStarted = performance.now();
    initialization = (async () => {
      try {
        await adoptSession(
          staticMode
            ? {
                configured: false,
                connected: false,
                oauthConfigured: false,
                staticMode: true,
              }
            : await api("/api/session"),
        );
      } catch (error) {
        update({ error: error.message, busy: false, backendUnavailable: true });
      } finally {
        update({ ready: true });
      }
    })();
    return initialization;
  }
  /** Fetch verified details for a bounded shortlist, never render unverified MAL list stubs. */
  async function loadRecommendations({ force = false } = {}) {
    if (
      (!recommendationsUnlocked(state.reactions) &&
        !state.recommendationsReady) ||
      state.recommendationsLoading ||
      !state.onboardingComplete
    )
      return;
    if (
      !force &&
      (state.recommendationsReady || state.recommendationPicks.length)
    )
      return;
    const generation = sessionGeneration;
    const finishTiming = diagnostics.start("recommendations_total");
    update({
      recommendationError: "",
      recommendationsLoading: true,
      recommendationProgress: null,
    });
    try {
      await yieldToBrowser();
      const taste = buildRecommendationTaste();
      if (!taste) {
        update({
          recommendationPicks: [],
          recommendationPool: [],
          recommendationsReady: true,
        });
        return;
      }
      // Cached analysis is an enhancer: an unavailable snapshot must not hold
      // the entire leaderboard behind an optional request.
      // Give an already-cached server snapshot a short head start, including a
      // fresh snapshot on explicit Refresh. Slow enrichment continues in the
      // background and can never delay selection beyond this small grace period.
      await new Promise((resolve) => {
        const timer = setTimeout(resolve, 200);
        refreshTasteMetadata(force).finally(() => {
          clearTimeout(timer);
          resolve();
        });
      });
      // Reuse whole catalog pages before fetching individual taste neighbors.
      if (!state.preview)
        for (let n = 0; n < 3; n++) {
          if (
            eligibleCandidates(pool, recommendationRankingState()).length >=
              25 ||
            !(await refill())
          )
            break;
        }
      if (eligibleCandidates(pool, recommendationRankingState()).length < 25)
        await expandFromTaste();
      if (generation !== sessionGeneration) return;
      const candidates = new Map(pool.map((a) => [a.id, a]));
      for (const a of state.list)
        if (a.listStatus?.status === "plan_to_watch") candidates.set(a.id, a);
      for (const r of Object.values(state.reactions))
        if (r.action === "watch") candidates.set(r.anime.id, r.anime);
      const finishRank = diagnostics.start("recommendations_rank");
      const ranked = rankRecommendations([...candidates.values()], {
        ...recommendationRankingState(),
        limit: 75,
        // These are detail-check candidates, not rendered picks. Explain only
        // the final verified shortlist below, using its final ranking context.
        includeExplanations: false,
      });
      finishRank();
      const verified = [];
      let failures = 0;
      let checked = 0;
      let eligibleCount = 0;
      update({ recommendationProgress: 0 });
      // Three concurrent detail reads shorten the network wait without flooding MAL.
      // Settle a whole batch before continuing; retain ranking order regardless of
      // response order, and never leave requests running after releasing busy.
      let batchSize = 3;
      for (
        let offset = 0;
        offset < ranked.length &&
        eligibleCandidates(verified, recommendationRankingState()).length < 25;
        offset += batchSize
      ) {
        eligibleCount = eligibleCandidates(
          verified,
          recommendationRankingState(),
        ).length;
        batchSize = Math.min(3, 25 - eligibleCount);
        const batch = ranked.slice(offset, offset + batchSize);
        if (verified.length < 3)
          batch.forEach(({ anime }) => warmPreview(anime));
        const results = await Promise.allSettled(
          batch.map(({ anime }) =>
            state.preview ? Promise.resolve(anime) : animeDetails(anime.id),
          ),
        );
        if (generation !== sessionGeneration) return;
        for (const result of results) {
          if (result.status === "fulfilled") {
            const full = result.value;
            mergePool(full);
            verified.push(full);
            if (typeof window !== "undefined" && window.Image)
              void prepareArtwork(full.image, { priority: "low" });
            if (
              isEligible(
                full,
                state.reactions,
                state.list,
                activeSkips(),
                false,
                state.preferences,
              )
            )
              eligibleCount++;
          } else {
            failures++;
            if ([401, 429, 502, 503, 504].includes(result.reason.status))
              throw result.reason;
          }
          checked++;
        }
        eligibleCount = eligibleCandidates(
          verified,
          recommendationRankingState(),
        ).length;
        update({
          recommendationProgress: Math.floor((checked / ranked.length) * 100),
        });
        await yieldToBrowser();
      }
      if (generation !== sessionGeneration) return;
      const preparedPicks = rankRecommendations(verified, {
        ...recommendationRankingState(),
        metadata: pool,
      });
      // Covers are already warming during detail verification. Complete this
      // bounded batch before publishing so thumbnails don't arrive piecemeal.
      if (typeof window !== "undefined" && window.Image) {
        update({ recommendationProgress: null });
        await Promise.all([
          ...preparedPicks.map(({ anime }) =>
            prepareArtwork(anime.image, { priority: "low" }),
          ),
          ...(preparedPicks[0] ? [prepareCardMedia(preparedPicks[0].anime)] : []),
        ]);
      }
      if (generation !== sessionGeneration) return;
      update({
        recommendationPicks: preparedPicks,
        recommendationPreferences: state.preferences,
        recommendationPool: verified,
        recommendationsReady: true,
        recommendationsLoading: false,
        recommendationError: failures
          ? "Some anime details could not be checked. Try refreshing your picks."
          : "",
      });
    } catch (error) {
      if (generation !== sessionGeneration) return;
      update({
        recommendationError: error.message,
        recommendationsReady: true,
      });
    } finally {
      finishTiming();
      if (generation !== sessionGeneration) return;
      update({
        recommendationsLoading: false,
        recommendationProgress: null,
      });
      schedulePrefetch();
    }
  }
  function buildRecommendationTaste() {
    return (
      state.preferences.favoriteGenres.length > 0 ||
      state.preferences.favoriteAnime.length > 0 ||
      Object.keys(state.reactions).length > 0 ||
      state.list.some((a) => preferenceWeight(a) !== 0)
    );
  }
  return {
    cardDisplayed(id) {
      if (firstCardDisplayed || id !== state.current?.id || startupStarted === null) return;
      firstCardDisplayed = true;
      diagnostics.record?.({
        operation: "first_card_visible",
        elapsedMs: Math.round(performance.now() - startupStarted),
        pageElapsedMs: Math.round(performance.now()),
        reactions: Object.keys(state.reactions).length,
        listEntries: state.list.length,
      });
    },
    async syncAccount({ background = false } = {}) {
      if (accountRefresh) return accountRefresh;
      if (!cloudSync || state.busy) return;
      if (background && now() - lastAccountCheck < BACKGROUND_REFRESH_MS)
        return;
      if (!background) update({ busy: true });
      accountRefresh = (async () => {
        try {
          await cloudSync.refresh();
          update({ syncError: "" });
          if (!background && state.current && state.reactions[state.current.id])
            await next();
        } catch (error) {
          update({
            syncError: "Account sync is unavailable. " + error.message,
          });
        } finally {
          lastAccountCheck = now();
          accountRefresh = null;
          if (!background) update({ busy: false });
        }
      })();
      return accountRefresh;
    },
    retryAccountWrites: () => cloudSync?.flush().catch(() => {}),
    loadRecommendations,
    async inspectPersistence() {
      const key = "anime-shuffle:" + profileKey;
      let localCount = null,
        backupCount = null;
      try {
        localCount = Object.keys(
          JSON.parse(storage.getItem(key) || "{}").reactions || {},
        ).length;
      } catch {}
      try {
        backupCount = Object.keys(
          (await browserBackup?.read(key))?.reactions || {},
        ).length;
      } catch {}
      return {
        mode: state.session.account ? "account" : "guest",
        currentReactions: Object.keys(state.reactions).length,
        localStorageReactions: localCount,
        indexedDBReactions: browserBackup ? backupCount : null,
        storageError: state.storageError,
        syncError: state.syncError,
      };
    },
    inspectDiscovery() {
      return {
        lastSearch: lastDiscoverySearch ? { ...lastDiscoverySearch } : null,
        poolSize: pool.length,
        sources: { ...offsets },
        hasMorePages:
          !state.preview &&
          Object.values(offsets).some((offset) => offset !== null),
      };
    },
    async inspectEnrichment() {
      const server = state.preview
        ? { enabled: false, preview: true }
        : (await api("/api/taste")).enrichment;
      const taste = buildTaste(
        state.reactions,
        state.list,
        state.preferences,
        pool,
      );
      const candidates = [
        ...new Map(
          [state.current, ...state.recommendationPicks.map((p) => p.anime)]
            .filter(Boolean)
            .map((a) => [a.id, a]),
        ).values(),
      ];
      const items = candidates.map((a) => {
        const groups = taste.model.explain(a).groups;
        return {
          animeId: a.id,
          reviewTraits: a.reviewTaste?.traits?.length || 0,
          nuancedTraits: nuancedTraits(a).size,
          currentNuanceContribution: groups.nuance || 0,
          currentNuanceContextContribution: groups.nuanceblend || 0,
          episodeCoverage: a.episodeTaste?.complete
            ? "complete"
            : a.episodeTaste
              ? "partial"
              : "unknown",
          currentReviewContribution: groups.review || 0,
          currentReviewContextContribution: groups.reviewblend || 0,
          currentCommunityContribution: groups.community || 0,
        };
      });
      return {
        server,
        note: "Contributions use your current choices. Loaded shortlists stay fixed until Refresh picks.",
        historyWithNuancedTraits: [...taste.records.values()].filter(
          (r) => nuancedTraits(r.anime).size,
        ).length,
        historyWithReviewTraits: [...taste.records.values()].filter(
          (r) => r.anime.reviewTaste?.traits?.length,
        ).length,
        items,
      };
    },
    async searchAnime(query) {
      const term = query.trim();
      if (term.length < 2) return [];
      if (state.preview)
        return demo.filter((a) => matchesTitle(a, term)).slice(0, 8);
      return (await api("/api/search?q=" + encodeURIComponent(term))).data;
    },
    getSnapshot: () => state,
    getAnimeDetails(anime) {
      return state.preview ? Promise.resolve(anime) : animeDetails(anime.id);
    },
    subscribe(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    initialize,
    async authenticate(mode, username, password) {
      if (state.busy) throw new Error("Please wait for the current request.");
      if (!["register", "login"].includes(mode))
        throw new Error("Invalid account action.");
      const guest =
        mode === "register" && profileKey === "guest" && !state.session.account
          ? {
              reactions: state.reactions,
              preferences: state.preferences,
              onboardingComplete: state.onboardingComplete,
              settings: state.settings,
              skipUntil: { ...skipUntil },
            }
          : null;
      if (guest) await persist(false);
      update({ busy: true });
      try {
        const session = await api(`/api/account/${mode}`, {
          username,
          password,
          ...(guest
            ? {
                preferences: guest.preferences,
                onboardingComplete: guest.onboardingComplete,
              }
            : {}),
        });
        await adoptSession(session, guest);
        return state.onboardingComplete;
      } finally {
        update({ busy: false });
      }
    },
    announceRecommendationsUnlock() {
      if (
        !recommendationsUnlocked(state.reactions) ||
        state.settings.recommendationsNotified
      )
        return;
      update({
        settings: { ...state.settings, recommendationsNotified: true },
      });
      void persist();
    },
    visitWatchlist() {
      if (state.watchlistNewIds.length) update({ watchlistNewIds: [] });
    },
    visitRecommendations() {
      if (
        !recommendationsUnlocked(state.reactions) ||
        state.settings.recommendationsVisited
      )
        return;
      update({
        settings: {
          ...state.settings,
          recommendationsVisited: true,
          recommendationsNotified: true,
        },
      });
      void persist();
    },
    async finishViewingPreferences() {
      if (state.busy || !viewingPreferencesBefore) return;
      const before = viewingPreferencesBefore;
      viewingPreferencesBefore = null;
      if (sameData(before, state.preferences)) return;
      const eligible = (preferences) =>
        isEligible(
          state.current,
          state.reactions,
          state.list,
          new Set(),
          false,
          preferences,
        );
      // Close first; only replace a card made ineligible by these edits.
      if (!state.current || (eligible(before) && !eligible(state.preferences)))
        await next();
    },
    saveComparison(entries, animeId = state.current?.id) {
      if (state.busy || animeId !== state.current?.id) return;
      pendingComparison = entries.length ? { animeId, entries, generation: sessionGeneration } : null;
    },
    async saveViewingPreferences(input) {
      const preferences = normalizePreferences(input);
      const version = ++preferenceVersion;
      const accountId = state.session.account?.id;
      preferencesUnsynced = true;
      // Keep the loaded card and shortlist intact while the preferences dialog is open.
      viewingPreferencesBefore ??= state.preferences;
      update({ preferences });
      skipped.clear();
      const localSave = persist(false);
      const write = preferenceWrites
        .catch(() => {})
        .then(async () => {
          if (state.session.account?.id !== accountId)
            throw new Error("Your account changed. Please reopen preferences.");
          if (accountId) await api("/api/account/preferences", { preferences });
          const stored = await localSave;
          if (!stored && !accountId)
            throw new Error(
              "Your preferences could not be saved in this browser. Please retry.",
            );
          if (version === preferenceVersion) preferencesUnsynced = false;
        });
      preferenceWrites = write;
      return write;
    },
    async savePreferences(input, settings = {}) {
      if (state.busy) throw new Error("Please wait for the current request.");
      const preferences = normalizePreferences(input);
      update({ busy: true });
      try {
        if (state.session.account)
          await api("/api/account/preferences", { preferences });
        update({
          settings:
            typeof settings.autoAdd === "boolean" && state.session.connected
              ? { ...state.settings, autoAdd: settings.autoAdd }
              : state.settings,
          preferences,
          onboardingComplete: true,
        });
        history = history.filter((entry) => entry.fromRecommendations);
        update(undoState());
        skipped.clear();
        const stored = await persist();
        if (!stored && !state.session.account)
          throw new Error(
            "Your preferences could not be saved in this browser. Please retry.",
          );
        await cloudSync?.flush();
        // Filter edits do not change watchlist entries; only onboarding opt-in needs a sync.
        if (settings.autoAdd === true) await syncWatchlistToMal();
        await next();
      } finally {
        update({ busy: false });
      }
    },
    // A loaded card stays fixed unless the user has since decided that title.
    // Checking on entry avoids fetching Discover while using another page.
    async ensureUndecidedDiscovery() {
      if (state.busy || !state.current || !state.reactions[state.current.id])
        return;
      await next();
    },
    react,
    recordRecommendationExposure(id, context) {
      if (state.preview || state.reactions[id] || !state.onboardingComplete)
        return;
      recommendationEvents?.record(id, "impression", context);
    },
    recommendationHistory: () => recommendationEvents?.snapshot() || [],
    dismissReactionReason() {
      update({ lastReactionId: null });
    },
    async setReactionFeedback(id, input) {
      const before = state.reactions[id];
      if (!before)
        throw new Error(
          "This reaction was removed. Choose the anime again to add feedback.",
        );
      const after = {
        ...before,
        feedback: normalizeFeedback(input, before.action),
      };
      delete after.reason;
      update({ reactions: { ...state.reactions, [id]: after } });
      for (const entry of history)
        if (entry.anime.id === Number(id) && sameReaction(entry.after, before))
          entry.after = after;
      const saved = await persist();
      if (!saved)
        throw new Error(
          "Feedback is in this tab but could not be saved. Please retry.",
        );
      return true;
    },
    async setReactionReason(id, input) {
      const reason = normalizeReactionReason(input),
        before = state.reactions[id];
      if (!before || !reason) return;
      const after = { ...before, reason };
      update({
        reactions: { ...state.reactions, [id]: after },
        lastReactionId: null,
      });
      // Keep Undo valid after adding feedback to the same decision.
      for (const entry of history)
        if (entry.anime.id === id && sameReaction(entry.after, before))
          entry.after = after;
      await persist();
      notify("Thanks—your next picks will take that into account.");
    },
    undo,
    skip,
    notify,
    retryBrowserSave: () => persist(false),
    dismissMessage: () => update({ message: "" }),
    retry: () => !state.busy && next(),
    revisit: () => {
      if (!state.busy) {
        skipped.clear();
        skipUntil = {};
        void persist(false);
        return next();
      }
    },
    async setAutoAdd(enabled) {
      if (state.busy || !state.session.connected) return;
      update({
        busy: true,
        settings: { ...state.settings, autoAdd: enabled },
        malSyncError: "",
      });
      persist();
      try {
        await cloudSync?.flush();
        if (enabled) await syncWatchlistToMal();
      } catch (error) {
        update({
          malSyncError:
            "The MAL auto-add setting has not synced. " + error.message,
        });
      } finally {
        update({ busy: false });
      }
    },
    async syncSavedToMal() {
      if (state.busy || !state.session.connected) return;
      update({ busy: true });
      try {
        await syncWatchlistToMal();
      } finally {
        update({ busy: false });
      }
    },
    setSettings(patch) {
      update({ settings: { ...state.settings, ...patch } });
      persist();
    },
    async importWatchlist(text) {
      if (state.busy)
        throw new Error("Please wait for the current action to finish.");
      const entries = newWatchlistEntries(
        parseWatchlistImport(text),
        state.reactions,
        state.list,
      );
      update({ busy: true });
      try {
        if (
          text
            .replace(/^\uFEFF/, "")
            .trimStart()
            .startsWith("Anime Shuffle — ")
        ) {
          // Text exports omit cover art and detailed metadata. Reuse known titles,
          // then fetch missing details with bounded concurrency; failed lookups
          // still preserve the user's exported title rather than losing the save.
          let cursor = 0,
            completed = 0;
          const known = new Map(
            [...pool, ...state.list].map((anime) => [anime.id, anime]),
          );
          const worker = async () => {
            while (cursor < entries.length) {
              const entry = entries[cursor++];
              let anime = known.get(entry.anime.id);
              if (!anime && !state.preview) {
                try {
                  anime = await animeDetails(entry.anime.id);
                } catch {
                  /* Keep the validated text entry when MAL is unavailable. */
                }
              }
              if (anime) entry.anime = anime;
              notify(`Importing watchlist (${++completed}/${entries.length})…`);
            }
          };
          await Promise.all([worker(), worker()]);
        }
        const reactions = { ...state.reactions };
        for (const { anime, addedAt } of entries)
          reactions[anime.id] = { action: "watch", anime, at: addedAt };
        // Imported saves follow the same explicit MAL auto-add choice as other watchlist additions.
        update({ reactions });
        update(undoState());
        persist();
        if (state.settings.autoAdd && state.session.connected) {
          update({ busy: true });
          await syncWatchlistToMal();
        }
        await next();
        return entries.length;
      } finally {
        update({ busy: false });
      }
    },
    async removeSaved(id, confirmed = false) {
      if (state.busy) return { removed: false };
      update({ busy: true });
      try {
        // Finish any earlier upload before removing, so it cannot recreate the plan.
        if (watchlistSyncPending) await watchlistSyncPending;
        // Check connected accounts even for site-only saves: MAL may have changed
        // since the last automatic refresh. No local removal precedes MAL success.
        if (state.session.connected) {
          const result = await api("/api/plan/remove", { id, confirmed });
          if (result.confirmationRequired) return result;
        }
        const reactions = { ...state.reactions };
        delete reactions[id];
        pendingMalPlans.delete(id);
        history = history.filter((entry) => entry.anime.id !== id);
        update({
          reactions,
          list: state.list.filter((a) => a.id !== id),
          canUndo: history.length > 0,
          undoableIds: [],
        });
        update(undoState());
        persist();
        await cloudSync?.flush();
        notify("Removed from your watchlist.");
        return { removed: true };
      } catch (error) {
        notify(error.message);
        return { removed: false };
      } finally {
        update({ busy: false });
      }
    },
    async saveToMal(anime) {
      if (state.busy) return;
      update({
        busy: true,
        watchlistSaving: true,
        message: "",
        malSyncError: "",
      });
      try {
        await addToMal(anime);
      } catch (error) {
        update({
          malSyncError: "Could not save to MyAnimeList. " + error.message,
        });
      } finally {
        update({ busy: false });
      }
    },
    refreshList({ background = false, reuseStartupList = false } = {}) {
      if (malRefreshPending) return malRefreshPending;
      if (state.busy || !state.session.connected || state.preview) return;
      if (reuseStartupList && !pendingMalPlans.size) return;
      const generation = sessionGeneration;
      const pending = (async () => {
        try {
          if (watchlistSyncPending) await watchlistSyncPending;
          if (generation !== sessionGeneration) return;
          if (!reuseStartupList) await readList();
          if (generation !== sessionGeneration) return;
          if (
            (!background || !state.busy) &&
            (state.settings.autoAdd || pendingMalPlans.size)
          )
            await syncWatchlistToMal(false, state.settings.autoAdd);
          if (generation !== sessionGeneration || background) return;
          if (
            state.current &&
            state.list.some((anime) => anime.id === state.current.id)
          )
            await next();
          if (!state.malSyncError)
            notify(
              "MAL list refreshed. Refresh picks when you want a new shortlist.",
            );
        } catch (error) {
          if (generation === sessionGeneration)
            notify(
              "Couldn't refresh MyAnimeList. Using your last synced list. " +
                error.message,
            );
        }
      })().finally(() => {
        if (malRefreshPending === pending) malRefreshPending = null;
        if (generation === sessionGeneration)
          update({ malRefreshing: false, ...(!background && { busy: false }) });
      });
      malRefreshPending = pending;
      update({ malRefreshing: true, ...(!background && { busy: true }) });
      return pending;
    },
    async disconnect(malOnly = false) {
      try {
        await cloudSync?.flush();
        await api(malOnly ? "/api/mal/disconnect" : "/api/logout", {});
        return true;
      } catch (error) {
        notify(error.message);
        return false;
      }
    },
    clearLocal() {
      if (state.busy) return;
      history = [];
      skipped.clear();
      pendingMalPlans.clear();
      skipUntil = {};
      recent = [];
      update({
        reactions: {},
        lastReactionId: null,
        canUndo: false,
        undoableIds: [],
      });
      persist();
      return next();
    },
  };
}
