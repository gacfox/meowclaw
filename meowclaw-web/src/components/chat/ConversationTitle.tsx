import { useEffect, useRef } from "react";

const ACTIONS_RESERVE_PX = 60;
const SCROLL_DURATION_PER_PX = 0.1;

export function ConversationTitle({ title }: { title: string }) {
  const containerRef = useRef<HTMLDivElement>(null);
  const textRef = useRef<HTMLSpanElement>(null);

  useEffect(() => {
    const container = containerRef.current;
    const text = textRef.current;
    if (!container || !text) return;

    let frameId = 0;
    let disposed = false;
    const measure = () => {
      if (disposed) return;
      cancelAnimationFrame(frameId);
      frameId = requestAnimationFrame(() => {
        const overflow = Math.max(0, text.scrollWidth - container.clientWidth);
        if (overflow <= 1) {
          container.dataset.overflow = "false";
          container.style.removeProperty("--conversation-title-distance");
          container.style.removeProperty("--conversation-title-duration");
          return;
        }

        // Leave the title end visible immediately before the action buttons.
        const distance = overflow + ACTIONS_RESERVE_PX;
        const duration = Math.max(8, distance * SCROLL_DURATION_PER_PX);
        container.dataset.overflow = "true";
        container.style.setProperty("--conversation-title-distance", `-${distance}px`);
        container.style.setProperty("--conversation-title-duration", `${duration}s`);
      });
    };

    measure();
    const resizeObserver = new ResizeObserver(measure);
    resizeObserver.observe(container);
    resizeObserver.observe(text);
    void document.fonts.ready.then(measure);

    return () => {
      disposed = true;
      cancelAnimationFrame(frameId);
      resizeObserver.disconnect();
    };
  }, [title]);

  return (
    <div ref={containerRef} className="conversation-title min-w-0 flex-1" data-overflow="false">
      <span ref={textRef} className="conversation-title-text" title={title}>
        {title}
      </span>
    </div>
  );
}
