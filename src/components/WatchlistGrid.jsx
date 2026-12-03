import { useLayoutEffect, useRef } from "react";

/** Size the cover, metadata and actions together. Players expand below that row. */
export function WatchlistGrid({ className, children }) {
  const ref = useRef(null);
  const observeCards = useRef(null);
  useLayoutEffect(() => {
    const grid = ref.current;
    const view = grid.ownerDocument.defaultView;
    let applied = 0;
    const measure = () => {
      let height = 0;
      for (const body of grid.querySelectorAll(".saved-card-body")) {
        const meta = body.querySelector(".saved-meta");
        const footer = body.querySelector(".saved-footer");
        const cover = body.querySelector(".saved-image");
        if (!meta || !footer || !cover) continue;
        const style = view.getComputedStyle(body);
        const mainHeight = Math.max(
          meta.getBoundingClientRect().height,
          cover.getBoundingClientRect().height,
        );
        const footerHeight = footer.getBoundingClientRect().height;
        const inline = view.getComputedStyle(footer).gridRowStart === "1";
        const contentHeight = inline
          ? Math.max(mainHeight, footerHeight)
          : mainHeight + footerHeight + (parseFloat(style.rowGap) || 0);
        height = Math.max(height, Math.ceil(contentHeight));
      }
      if (height !== applied) {
        applied = height;
        if (height)
          grid.style.setProperty("--watchlist-body-height", `${height}px`);
        else grid.style.removeProperty("--watchlist-body-height");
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
