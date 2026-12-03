/** Shared, explicit consent control for first-time setup and account settings. */
export function MalWatchlistOption({ enabled, onChange, disabled }) {
  return (
    <div className="setting-row">
      <div>
        <strong>Sync existing saves and imports to MyAnimeList</strong>
        <p>
          “Would watch” adds new choices to MAL Plan to Watch while linked.
          Turn this on to also sync existing site saves and watchlist imports.
        </p>
      </div>
      <input
        type="checkbox"
        role="switch"
        aria-label="Sync existing saves and imports to MyAnimeList"
        checked={!!enabled}
        disabled={disabled}
        onChange={(event) => onChange(event.target.checked)}
      />
    </div>
  );
}
