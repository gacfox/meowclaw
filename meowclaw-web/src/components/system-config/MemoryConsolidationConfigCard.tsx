import { useEffect, useState } from "react";
import { Loader2, Play, Save } from "lucide-react";
import { toast } from "sonner";
import {
  getMemoryConsolidationConfig,
  getMemoryConsolidationStatus,
  triggerMemoryConsolidation,
  updateMemoryConsolidationConfig,
} from "@/services/memory-consolidation";
import type {
  MemoryConsolidationConfig,
  MemoryConsolidationStatus,
  MemoryConsolidationTriggerType,
} from "@/types";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";

const DEFAULT_CONFIG: MemoryConsolidationConfig = {
  enabled: false,
  triggerType: "CRON",
  cronExpression: "0 0 3 * * *",
  intervalMinutes: 1440,
};

const DEFAULT_STATUS: MemoryConsolidationStatus = {
  state: "IDLE",
  runId: null,
  startedAt: null,
  finishedAt: null,
  currentAgentId: null,
  currentAgentName: null,
  totalAgents: 0,
  processedAgents: 0,
  sampledCount: 0,
  processedCount: 0,
  mergedCount: 0,
  orphanEntityCount: 0,
  llmFailureCount: 0,
  staleSkipCount: 0,
  indexFailureCount: 0,
  failedCount: 0,
  error: null,
};

export function MemoryConsolidationConfigCard() {
  const [config, setConfig] = useState<MemoryConsolidationConfig>(DEFAULT_CONFIG);
  const [status, setStatus] = useState<MemoryConsolidationStatus>(DEFAULT_STATUS);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [triggering, setTriggering] = useState(false);

  useEffect(() => {
    const load = async () => {
      try {
        const [nextConfig, nextStatus] = await Promise.all([
          getMemoryConsolidationConfig(),
          getMemoryConsolidationStatus(),
        ]);
        setConfig(nextConfig);
        setStatus(nextStatus);
      } catch (err) {
        toast.error(err instanceof Error ? err.message : "加载离线记忆整理配置失败");
      } finally {
        setLoading(false);
      }
    };
    void load();
  }, []);

  useEffect(() => {
    if (status.state !== "RUNNING") return;
    const timer = window.setInterval(() => {
      void getMemoryConsolidationStatus()
        .then(setStatus)
        .catch(() => undefined);
    }, 2000);
    return () => window.clearInterval(timer);
  }, [status.state]);

  const saveConfig = async (enabled = config.enabled) => {
    if (saving) return;
    setSaving(true);
    try {
      const nextConfig = await updateMemoryConsolidationConfig({
        enabled,
        triggerType: config.triggerType,
        cronExpression: config.cronExpression.trim(),
        intervalMinutes: config.intervalMinutes,
      });
      setConfig(nextConfig);
      toast.success(enabled ? "离线记忆自动整理配置已保存并启用" : "离线记忆整理配置已保存");
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "保存离线记忆整理配置失败");
    } finally {
      setSaving(false);
    }
  };

  const triggerOnce = async () => {
    if (triggering || status.state === "RUNNING") return;
    setTriggering(true);
    try {
      const result = await triggerMemoryConsolidation();
      setStatus(result.data);
      toast.success(result.message);
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "启动离线记忆整理失败");
    } finally {
      setTriggering(false);
    }
  };

  const running = status.state === "RUNNING";
  const busy = loading || saving || triggering;

  return (
    <Card>
      <CardHeader>
        <CardTitle>离线记忆整理</CardTitle>
        <CardDescription>
          随机抽样长期记忆，由辅助 LLM 保守合并重复内容，并清理没有关系的孤立实体。
        </CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-6">
        <div className="flex items-start justify-between gap-6">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="memory-consolidation-enabled" className="text-sm font-medium">
              启用自动整理
            </Label>
            <p className="text-sm text-muted-foreground">
              默认关闭，开启后可配置调度并手动整理。
            </p>
          </div>
          <Switch
            id="memory-consolidation-enabled"
            checked={config.enabled}
            onCheckedChange={(enabled) => void saveConfig(enabled)}
            disabled={busy}
            aria-label="启用离线记忆自动整理"
          />
        </div>

        {config.enabled && (
          <>
            <div className="grid gap-4 border-t pt-6 sm:grid-cols-2">
              <div className="flex flex-col gap-2">
                <Label htmlFor="memory-consolidation-trigger-type">触发方式</Label>
                <Select
                  value={config.triggerType}
                  onValueChange={(triggerType) => setConfig((current) => ({
                    ...current,
                    triggerType: triggerType as MemoryConsolidationTriggerType,
                  }))}
                  disabled={busy}
                >
                  <SelectTrigger id="memory-consolidation-trigger-type">
                    <SelectValue />
                  </SelectTrigger>
                  <SelectContent>
                    <SelectItem value="CRON">Cron 表达式</SelectItem>
                    <SelectItem value="FIXED_INTERVAL">固定间隔</SelectItem>
                  </SelectContent>
                </Select>
              </div>

              {config.triggerType === "CRON" ? (
                <div className="flex flex-col gap-2">
                  <Label htmlFor="memory-consolidation-cron">Cron 表达式</Label>
                  <Input
                    id="memory-consolidation-cron"
                    value={config.cronExpression}
                    onChange={(event) => setConfig((current) => ({
                      ...current,
                      cronExpression: event.target.value,
                    }))}
                    placeholder="0 0 3 * * *"
                    spellCheck={false}
                    disabled={busy}
                  />
                  <p className="text-xs text-muted-foreground">六段格式：秒 分 时 日 月 周；默认每天 03:00。</p>
                </div>
              ) : (
                <div className="flex flex-col gap-2">
                  <Label htmlFor="memory-consolidation-interval">整理间隔（分钟）</Label>
                  <Input
                    id="memory-consolidation-interval"
                    type="number"
                    min={10}
                    step={1}
                    value={config.intervalMinutes}
                    onChange={(event) => setConfig((current) => ({
                      ...current,
                      intervalMinutes: Number(event.target.value),
                    }))}
                    disabled={busy}
                  />
                  <p className="text-xs text-muted-foreground">至少 10 分钟；与上一次调度间隔触发，运行期间不重复执行。</p>
                </div>
              )}
            </div>

            <div className="flex flex-wrap justify-end gap-2 border-t pt-6">
              <Button type="button" variant="outline" disabled={busy} onClick={() => void saveConfig()}>
                {saving ? <Loader2 className="animate-spin" /> : <Save />}
                {saving ? "保存中..." : "保存配置"}
              </Button>
              <Button type="button" disabled={busy || running} onClick={() => void triggerOnce()}>
                {triggering || running ? <Loader2 className="animate-spin" /> : <Play />}
                {running ? "整理中..." : triggering ? "提交中..." : "立即整理一次"}
              </Button>
            </div>
          </>
        )}
      </CardContent>
    </Card>
  );
}
