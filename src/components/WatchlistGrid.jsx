import { useLayoutEffect, useRef } from "react";

/** Equalize normal cards across the whole page without including an open player.
 * Measure intrinsic content rather than the card/row height, so a taller preview
 * cannot feed back into the shared size. Keep the active card's last cover size.
 */
export function WatchlistGrid({ className, children }) {
  const ref = useRef(null);
  const observeCards = useRef(null);
  useLayoutEffect(() => {
    const grid = ref.current;
    const view = grid.ownerDocument.defaultView;
    const heights = new Map();
    let applied = 0;
    const measure = () => {
      const cards = new Set(grid.querySelectorAll(":scope > .saved-card"));
      for (const card of heights.keys()) {
        if (!cards.has(card)) heights.delete(card);
      }
      for (const card of cards) {
        if (card.querySelector(".trailer-panel:not([hidden])")) continue;
        const meta = card.querySelector(".saved-meta");
        const footer = card.querySelector(".saved-footer");
        const cover = card.querySelector(".saved-image");
        if (!meta || !footer || !cover) continue;
        const style = view.getComputedStyle(card);
        const mainHeight = Math.max(
          meta.getBoundingClientRect().height,
          cover.getBoundingClientRect().height,
        );
        const footerHeight = footer.getBoundingClientRect().height;
        const inline = view.getComputedStyle(footer).gridRowStart === "1";
        const contentHeight = inline
          ? Math.max(mainHeight, footerHeight)
          : mainHeight + footerHeight + (parseFloat(style.rowGap) || 0);
        const inset = [
          "paddingTop",
          "paddingBottom",
          "borderTopWidth",
          "borderBottomWidth",
        ].reduce((sum, key) => sum + (parseFloat(style[key]) || 0), 0);
        heights.set(card, Math.ceil(contentHeight + inset));
      }
      const height = Math.max(0, ...heights.values());
      if (height !== applied) {
        applied = height;
        grid.style.setProperty("--watchlist-card-height", `${height}px`);
      }
    };
    const resize = view.ResizeObserver && new view.ResizeObserver(measure);
    const observe = () => {
      resize?.disconnect();
      resize?.observe(grid);
      grid
        .querySelectorAll(".saved-meta, .saved-footer, .saved-image")
        .forEach((el) => resize?.observe(el));
      measure();
    };
    const changes = new view.MutationObserver(observe);
    changes.observe(grid, {
      childList: true,
      subtree: true,
      characterData: true,
    });
    observeCards.current = observe;
    view.addEventListener("resize", measure);
    return () => {
      resize?.disconnect();
      changes.disconnect();
      observeCards.current = null;
      view.removeEventListener("resize", measure);
    };
  }, []);
  useLayoutEffect(() => {
    observeCards.current?.();
  }, [children]);
  return (
    <div ref={ref} className={className}>
      {children}
    </div>
  );
}
