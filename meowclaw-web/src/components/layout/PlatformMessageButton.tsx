import { useEffect, useRef, useState } from "react";
import { Mail } from "lucide-react";
import { useNavigate } from "react-router-dom";
import { Button } from "@/components/ui/button";
import {
  getPlatformMessageUnreadCount,
  PLATFORM_MESSAGE_CHANGED_EVENT,
} from "@/services/platform-message";

const POLL_INTERVAL_MS = 10000;

export function PlatformMessageButton() {
  const navigate = useNavigate();
  const [unreadCount, setUnreadCount] = useState(0);
  const timeoutRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    let active = true;
    let requesting = false;

    const refresh = async () => {
      if (requesting) return;
      requesting = true;
      if (timeoutRef.current) {
        clearTimeout(timeoutRef.current);
        timeoutRef.current = null;
      }
      try {
        const count = await getPlatformMessageUnreadCount();
        if (active) setUnreadCount(count);
      } catch {
        // 请求失败时保留上一次未读数
      } finally {
        requesting = false;
        if (active) timeoutRef.current = setTimeout(refresh, POLL_INTERVAL_MS);
      }
    };

    const handleRefresh = () => void refresh();
    void refresh();
    window.addEventListener("focus", handleRefresh);
    window.addEventListener(PLATFORM_MESSAGE_CHANGED_EVENT, handleRefresh);

    return () => {
      active = false;
      if (timeoutRef.current) {
        clearTimeout(timeoutRef.current);
        timeoutRef.current = null;
      }
      window.removeEventListener("focus", handleRefresh);
      window.removeEventListener(PLATFORM_MESSAGE_CHANGED_EVENT, handleRefresh);
    };
  }, []);

  const label = unreadCount > 0 ? `站内信，${unreadCount} 条未读` : "站内信";

  return (
    <Button
      variant="ghost"
      size="icon-sm"
      className="relative"
      aria-label={label}
      title={label}
      onClick={() => navigate("/platform-message")}
    >
      <Mail className="size-4" />
      {unreadCount > 0 && (
        <span aria-hidden className="absolute right-0.5 top-0.5 size-2 rounded-full bg-red-500 ring-2 ring-background" />
      )}
    </Button>
  );
}
