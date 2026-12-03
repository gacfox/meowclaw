import { useState } from "react";
import { ChevronDown, Loader2, MessageSquareMore, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import { cn } from "@/lib/utils";

export interface PendingInterjectionItem {
  id: string;
  content: string;
}

interface PendingInterjectionsProps {
  items: PendingInterjectionItem[];
  onCancel: (interjectionId: string) => Promise<void>;
}

export function PendingInterjections({ items, onCancel }: PendingInterjectionsProps) {
  const [expanded, setExpanded] = useState(false);
  const [cancellingIds, setCancellingIds] = useState<Set<string>>(new Set());
  const latest = items[items.length - 1];
  const summary = items.length === 1
    ? `等待插入：${latest.content}`
    : `${items.length} 条插嘴等待插入 · 最新：${latest.content}`;

  const cancel = async (interjectionId: string) => {
    if (cancellingIds.has(interjectionId)) return;
    setCancellingIds((previous) => new Set(previous).add(interjectionId));
    try {
      await onCancel(interjectionId);
    } finally {
      setCancellingIds((previous) => {
        const next = new Set(previous);
        next.delete(interjectionId);
        return next;
      });
    }
  };

  const cancelButton = (item: PendingInterjectionItem) => (
    <Tooltip>
      <TooltipTrigger asChild>
        <Button
          variant="ghost"
          size="icon-xs"
          className="size-6 shrink-0 text-muted-foreground"
          aria-label="取消插嘴"
          title="取消插嘴"
          disabled={cancellingIds.has(item.id)}
          onClick={() => void cancel(item.id)}
        >
          {cancellingIds.has(item.id) ? <Loader2 className="animate-spin" /> : <X />}
        </Button>
      </TooltipTrigger>
      <TooltipContent>取消这条尚未插入的消息</TooltipContent>
    </Tooltip>
  );

  return (
    <section className="mb-2 overflow-hidden rounded-lg border bg-muted/40 text-xs" aria-label="待插入消息队列">
      <div className="flex h-8 min-w-0 items-center gap-1 px-1.5">
        <button
          type="button"
          className="flex h-full min-w-0 flex-1 items-center gap-1.5 rounded px-1 text-left outline-none focus-visible:bg-muted"
          aria-expanded={expanded}
          onClick={() => setExpanded((value) => !value)}
        >
          <MessageSquareMore className="size-3.5 shrink-0 text-muted-foreground" />
          <span className="min-w-0 flex-1 truncate text-muted-foreground" title={summary}>{summary}</span>
          <ChevronDown className={cn("size-3.5 shrink-0 text-muted-foreground transition-transform", expanded && "rotate-180")} />
        </button>
        {!expanded && items.length === 1 && cancelButton(items[0])}
      </div>
      {expanded && (
        <div className="max-h-40 space-y-1 overflow-y-auto border-t px-2 py-1.5">
          <div className="text-muted-foreground">将在当前步骤结束后按顺序插入</div>
          {items.map((item, index) => (
            <div key={item.id} className="flex items-start gap-2 rounded-md bg-background/70 px-2 py-1.5">
              <span className="shrink-0 text-muted-foreground">{index + 1}.</span>
              <div className="min-w-0 flex-1 whitespace-pre-wrap break-words">{item.content}</div>
              {cancelButton(item)}
            </div>
          ))}
        </div>
      )}
    </section>
  );
}
