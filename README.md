# Anime Shuffle

[Open Anime Shuffle](https://animeshuffle.com) · [Try the seven-title demo](https://dc1818.github.io/AnimeShuffle/)

Anime Shuffle helps you choose what to watch next. You can like a show you've seen without wanting more shows like it on your watchlist. The app keeps those decisions separate: **Good** and **Bad** rate what you've seen; **Would watch** and **Won't watch** tell it what you're interested in seeing.

## Try it

1. Start as a guest and pick a few favorites, or connect MyAnimeList to use your existing watch history.
2. Open **Discover** and react to a few titles. If you're undecided, skip a title instead of rating it.
3. Open **Recommendations** to see a ranked shortlist. Expand a pick to see why it made the list, or save it to your watchlist. You can also sync saved titles to MyAnimeList's Plan to Watch list.

## Inside the app

The interface is written in React and JavaScript. The hosted backend runs on Cloudflare Workers and stores account data in a SQLite-backed Durable Object. MyAnimeList sign-in uses OAuth; tokens stay on the backend. A guest's watchlist stays in their browser.

The recommendation logic lives in [src/lib/recommend.js](src/lib/recommend.js). For the other end of the flow, see the [React components](src/components/) that turn picks into cards and watchlist entries. The [tests](test/) cover recommendations, interface behavior, API calls, and persistence.

## Run it locally

From the repository root, use Node 22.22.2+ on the 22.x line, 24.15.0+ on 24.x, or 26+:

```sh
npm ci
npm run build
npm start
```

Open [localhost:5173](http://localhost:5173). Without MyAnimeList credentials you'll get the seven-title sample catalog. To use live data, follow the [MyAnimeList setup instructions](PROJECT_GUIDE.md#enable-myanimelist-locally). Run `npm test` for the test suite.

[Recommendation details](PROJECT_GUIDE.md#how-recommendations-are-chosen) · [Admin and research tools](PROJECT_GUIDE.md#research-workspace) · [Third-party notices](THIRD_PARTY_NOTICES.txt)
