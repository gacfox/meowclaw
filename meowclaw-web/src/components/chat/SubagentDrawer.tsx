import { useEffect, useState } from "react";
import type { ChatEventBatchDTO, ChatEventDTO } from "@/types";
import { listBatches, watchStream } from "@/services/conversation";
import { Sheet, SheetContent, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { BatchBubble } from "@/components/chat/ChatEventBubble";
import { Bot, Loader2 } from "lucide-react";

function mergeLiveEvent(events: ChatEventDTO[], event: ChatEventDTO): ChatEventDTO[] {
  if (event.type === "thinking_delta" || event.type === "content_delta") {
    const type = event.type === "thinking_delta" ? "thinking" : "content";
    const last = events[events.length - 1];
    if (last?.type === type) {
      return [...events.slice(0, -1), { ...last, content: (last.content ?? "") + (event.content ?? "") }];
    }
    return [...events, { ...event, type }];
  }
  if (event.type === "thinking" || event.type === "content") {
    const last = events[events.length - 1];
    return last?.type === event.type ? [...events.slice(0, -1), event] : [...events, event];
  }
  if (event.type === "tool_call" || event.type === "error" || event.type === "stopped") {
    return [...events, event];
  }
  if (event.type === "tool_result" || event.type === "approval" || event.type === "subagent") {
    const index = event.toolCallId == null ? -1 : events.findIndex((item) =>
      item.type === event.type && item.toolCallId === event.toolCallId);
    if (index >= 0) {
      const updated = [...events];
      updated[index] = event;
      return updated;
    }
    return [...events, event];
  }
  return events;
}

async function consumeEventStream(
  stream: ReadableStream<Uint8Array>,
  onEvent: (event: ChatEventDTO) => void,
) {
  const reader = stream.getReader();
  const decoder = new TextDecoder();
  let buffer = "";
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    const lines = buffer.split("\n");
    buffer = lines.pop() ?? "";
    for (const line of lines) {
      if (!line.startsWith("data:")) continue;
      const json = line.slice(5).trim();
      if (!json || json === "[DONE]") continue;
      try {
        onEvent(JSON.parse(json) as ChatEventDTO);
      } catch { /* 跳过无法解析的事件 */ }
    }
  }
}

/**
 * 子智能体运行流程查看抽屉：历史使用批次快照，运行中通过SSE更新，连接失败后回退轮询。
 */
export function SubagentDrawer({
  childConversationId,
  description,
  open,
  onClose,
}: {
  childConversationId: number;
  description?: string;
  open: boolean;
  onClose: () => void;
}) {
  const [batches, setBatches] = useState<ChatEventBatchDTO[]>([]);
  const [running, setRunning] = useState(false);
  const [streamingBatchId, setStreamingBatchId] = useState<number | null>(null);
  const [liveEvents, setLiveEvents] = useState<ChatEventDTO[] | null>(null);

  useEffect(() => {
    if (!open) return;
    let cancelled = false;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const controller = new AbortController();

    const schedulePoll = () => {
      if (cancelled) return;
      if (timer) clearTimeout(timer);
      timer = setTimeout(() => void poll(), 2000);
    };

    const refresh = async () => {
      const list = await listBatches(childConversationId);
      if (cancelled) return null;
      setBatches(list);
      return list;
    };

    const poll = async () => {
      try {
        const list = await refresh();
        if (!list) return;
        const anyRunning = list.some((batch) => batch.status === "RUNNING");
        setRunning(anyRunning);
        if (anyRunning) schedulePoll();
      } catch {
        schedulePoll();
      }
    };

    const reconcileAfterStream = async () => {
      setStreamingBatchId(null);
      setLiveEvents(null);
      try {
        const list = await refresh();
        if (!list) return;
        const anyRunning = list.some((batch) => batch.status === "RUNNING");
        setRunning(anyRunning);
        if (anyRunning) schedulePoll();
      } catch {
        schedulePoll();
      }
    };

    const attachWatch = async () => {
      try {
        const stream = await watchStream(childConversationId, controller.signal);
        if (cancelled) return;
        await consumeEventStream(stream, (event) => {
          if (!cancelled) setLiveEvents((previous) => mergeLiveEvent(previous ?? [], event));
        });
      } catch {
        // 主动关闭或切换子智能体时无需回退轮询
      }
      if (!cancelled) await reconcileAfterStream();
    };

    const initialize = async () => {
      try {
        const list = await refresh();
        if (!list) return;
        const runningBatch = list.find((batch) => batch.status === "RUNNING");
        setRunning(runningBatch != null);
        if (runningBatch) {
          setStreamingBatchId(runningBatch.id);
          await attachWatch();
        }
      } catch {
        schedulePoll();
      }
    };

    void initialize();
    return () => {
      cancelled = true;
      if (timer) clearTimeout(timer);
      controller.abort();
    };
  }, [open, childConversationId]);

  return (
    <Sheet open={open} onOpenChange={(o) => { if (!o) onClose(); }}>
      <SheetContent side="right" className="w-full max-w-full overflow-y-auto sm:w-[520px] sm:max-w-[520px]">
        <SheetHeader>
          <SheetTitle className="flex items-center gap-2 text-sm">
            <Bot className="size-4" />
            子智能体：{description ?? "子任务"}
            {running && <Loader2 className="size-3.5 animate-spin text-muted-foreground" />}
          </SheetTitle>
        </SheetHeader>
        <div className="space-y-4 p-4">
          {batches.length === 0 && (
            <div className="py-8 text-center text-sm text-muted-foreground">加载中...</div>
          )}
          {batches.map((batch) => (
            <div key={batch.id} className="space-y-2">
              <div className="max-w-[90%] rounded-lg bg-primary px-3 py-2 text-sm text-primary-foreground">
                <div className="whitespace-pre-wrap">{batch.userContent}</div>
              </div>
              <BatchBubble
                events={batch.id === streamingBatchId && liveEvents != null ? liveEvents : batch.events ?? []}
                running={batch.status === "RUNNING"}
              />
              {batch.status === "ERROR" && batch.errorMessage && (
                <div className="text-sm text-destructive">{batch.errorMessage}</div>
              )}
            </div>
          ))}
        </div>
      </SheetContent>
    </Sheet>
  );
}
