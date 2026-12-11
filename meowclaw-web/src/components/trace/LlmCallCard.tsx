import { useState } from "react";
import type { LlmCallLogItem, LlmCallLogSummary } from "@/types";
import { getTraceLlmCallDetail } from "@/services/trace";
import { JsonViewer } from "@/components/json-viewer/JsonViewer";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { ArrowDown, ArrowUp, ChevronRight, Database, Zap } from "lucide-react";
import { formatTraceTimestamp } from "./traceUtils";

const PURPOSE_LABELS: Record<string, string> = {
  agent: "主循环",
  title: "标题",
  recap: "摘要",
  memory: "记忆",
};

interface LlmCallCardProps {
  batchId: number;
  call: LlmCallLogSummary;
}

export function LlmCallCard({ batchId, call }: LlmCallCardProps) {
  const [fullCall, setFullCall] = useState<LlmCallLogItem | null>(null);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const outputTokensPerSecond = call.status === "SUCCESS" && call.durationMs != null
    && call.durationMs > 0 && call.outputTokens > 0
    ? call.outputTokens / (call.durationMs / 1000)
    : null;

  const loadDetail = async () => {
    if (fullCall || loading) return;
    setLoading(true);
    setLoadError(null);
    try {
      setFullCall(await getTraceLlmCallDetail(batchId, call.id));
    } catch (err) {
      setLoadError(err instanceof Error ? err.message : "调用报文加载失败");
    } finally {
      setLoading(false);
    }
  };

  return (
    <details
      className="group rounded-lg border text-sm"
      onToggle={(event) => {
        if (event.currentTarget.open) void loadDetail();
      }}
    >
      <summary className="flex cursor-pointer list-none flex-wrap items-center gap-2 p-3 [&::-webkit-details-marker]:hidden">
        <ChevronRight className="size-3.5 shrink-0 transition-transform group-open:rotate-90" />
        <Badge variant="outline">{PURPOSE_LABELS[call.purpose ?? ""] ?? call.purpose ?? "未知"}</Badge>
        <span className="font-mono text-xs">{call.model}</span>
        {call.status === "ERROR"
          ? <Badge variant="destructive">失败</Badge>
          : <Badge variant="secondary">成功</Badge>}
        <span className="ml-auto flex flex-wrap items-center justify-end gap-2 text-xs text-muted-foreground">
          <span className="inline-flex items-center gap-0.5"><ArrowUp className="size-3" />{call.inputTokens}</span>
          <span className="inline-flex items-center gap-0.5"><ArrowDown className="size-3" />{call.outputTokens}</span>
          {call.cachedTokens != null && call.cachedTokens > 0 && (
            <span title="缓存输入 Tokens" className="inline-flex items-center gap-0.5">
              <Database className="size-3" />
              {call.cachedTokens}
            </span>
          )}
          {outputTokensPerSecond != null && (
            <span title="平均输出速度" className="inline-flex items-center gap-0.5">
              <Zap className="size-3" />
              {outputTokensPerSecond.toFixed(1)} tok/s
            </span>
          )}
          {call.durationMs != null && <span>{(call.durationMs / 1000).toFixed(1)}s</span>}
          <span>{formatTraceTimestamp(call.createdAt)}</span>
        </span>
      </summary>
      <div className="border-t p-3">
        {loading ? (
          <div className="py-4 text-center text-xs text-muted-foreground">调用报文加载中...</div>
        ) : loadError ? (
          <div className="flex flex-col items-center gap-2 py-3 text-xs">
            <span className="text-destructive">{loadError}</span>
            <Button variant="outline" size="sm" onClick={() => void loadDetail()}>重试</Button>
          </div>
        ) : fullCall && (
          <div className="flex flex-col gap-3">
            {fullCall.errorMessage && (
              <div className="rounded bg-destructive/10 p-2 text-xs text-destructive">{fullCall.errorMessage}</div>
            )}
            {fullCall.reasoningContent && (
              <details className="text-xs">
                <summary className="cursor-pointer text-muted-foreground">推理内容</summary>
                <pre className="mt-1 max-h-64 overflow-auto whitespace-pre-wrap rounded bg-muted p-2">{fullCall.reasoningContent}</pre>
              </details>
            )}
            <div className="text-xs">
              <div className="mb-1 text-muted-foreground">请求消息</div>
              <JsonViewer raw={fullCall.requestMessages} maxHeightClass="max-h-96" />
            </div>
            {fullCall.responseContent != null && fullCall.responseContent.trim() !== "" && (
              <div className="text-xs">
                <div className="mb-1 text-muted-foreground">响应内容</div>
                <pre className="mt-1 max-h-64 overflow-auto whitespace-pre-wrap rounded bg-muted p-2">{fullCall.responseContent}</pre>
              </div>
            )}
            {fullCall.responseToolCalls && (
              <div className="text-xs">
                <div className="mb-1 text-muted-foreground">响应工具调用</div>
                <JsonViewer raw={fullCall.responseToolCalls} maxHeightClass="max-h-64" />
              </div>
            )}
          </div>
        )}
      </div>
    </details>
  );
}
