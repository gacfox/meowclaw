import { useEffect, useState } from "react";
import { Copy, KeyRound, Loader2, RefreshCw, Trash2 } from "lucide-react";
import { toast } from "sonner";
import {
  generateA2AApiKey,
  getA2AConfig,
  revokeA2AApiKey,
  updateA2AConfig,
} from "@/services/a2a";
import type { A2AAgentEndpoint, A2AApiKey, A2AConfig } from "@/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Switch } from "@/components/ui/switch";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";

const DEFAULT_CONFIG: A2AConfig = {
  enabled: false,
  publicBaseUrl: "",
  apiKeyConfigured: false,
  apiKeyPrefix: "",
  apiKeyCreatedAt: null,
  agents: [],
};

async function copyText(text: string, label: string) {
  try {
    await navigator.clipboard.writeText(text);
    toast.success(`${label}已复制`);
  } catch {
    toast.error("复制失败，请手动复制");
  }
}

function AgentEndpoint({ agent }: { agent: A2AAgentEndpoint }) {
  const endpoints = [
    { label: "AgentCard URL", value: agent.agentCardUrl },
    { label: "JSON-RPC URL", value: agent.jsonRpcUrl },
  ];

  return (
    <div className="rounded-lg border p-3">
      <div className="mb-3 flex flex-wrap items-center gap-2">
        <span className="text-sm font-medium">{agent.agentName}</span>
        <Badge variant="outline">ID：{agent.agentId}</Badge>
      </div>
      <div className="flex flex-col gap-3">
        {endpoints.map((endpoint) => (
          <div key={endpoint.label} className="flex items-start gap-2">
            <div className="min-w-0 flex-1">
              <div className="text-xs text-muted-foreground">{endpoint.label}</div>
              <code className="mt-1 block break-all rounded-md bg-muted px-2 py-1.5 text-xs">
                {endpoint.value}
              </code>
            </div>
            <Button
              type="button"
              variant="ghost"
              size="icon-sm"
              className="mt-5"
              title={`复制${endpoint.label}`}
              aria-label={`复制${agent.agentName}的${endpoint.label}`}
              onClick={() => void copyText(endpoint.value, endpoint.label)}
            >
              <Copy />
            </Button>
          </div>
        ))}
      </div>
    </div>
  );
}

export function A2AConfigCard() {
  const [config, setConfig] = useState<A2AConfig>(DEFAULT_CONFIG);
  const [publicBaseUrl, setPublicBaseUrl] = useState("");
  const [loading, setLoading] = useState(true);
  const [configSaving, setConfigSaving] = useState(false);
  const [keySaving, setKeySaving] = useState(false);
  const [resetConfirmOpen, setResetConfirmOpen] = useState(false);
  const [revokeConfirmOpen, setRevokeConfirmOpen] = useState(false);
  const [generatedKey, setGeneratedKey] = useState<A2AApiKey | null>(null);

  useEffect(() => {
    const loadConfig = async () => {
      try {
        const nextConfig = await getA2AConfig();
        setConfig(nextConfig);
        setPublicBaseUrl(nextConfig.publicBaseUrl);
      } catch (err) {
        toast.error(err instanceof Error ? err.message : "加载 A2A 配置失败");
      } finally {
        setLoading(false);
      }
    };
    void loadConfig();
  }, []);

  const applyConfig = (nextConfig: A2AConfig) => {
    setConfig(nextConfig);
    setPublicBaseUrl(nextConfig.publicBaseUrl);
  };

  const saveConfig = async (enabled: boolean, successMessage: string) => {
    if (configSaving) return;
    setConfigSaving(true);
    try {
      const nextConfig = await updateA2AConfig({
        enabled,
        publicBaseUrl: publicBaseUrl.trim(),
      });
      applyConfig(nextConfig);
      toast.success(successMessage);
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "保存 A2A 配置失败");
    } finally {
      setConfigSaving(false);
    }
  };

  const handleGenerateKey = async (isReset: boolean) => {
    if (keySaving) return;
    setKeySaving(true);
    try {
      const apiKey = await generateA2AApiKey();
      setConfig((current) => ({
        ...current,
        apiKeyConfigured: true,
        apiKeyPrefix: apiKey.prefix,
        apiKeyCreatedAt: apiKey.createdAt,
      }));
      setGeneratedKey(apiKey);
      setResetConfirmOpen(false);
      toast.success(isReset ? "API 密钥已重置" : "API 密钥已生成");
    } catch (err) {
      toast.error(err instanceof Error ? err.message : `${isReset ? "重置" : "生成"} API 密钥失败`);
    } finally {
      setKeySaving(false);
    }
  };

  const handleRevokeKey = async () => {
    if (keySaving) return;
    setKeySaving(true);
    try {
      const nextConfig = await revokeA2AApiKey();
      applyConfig(nextConfig);
      setRevokeConfirmOpen(false);
      toast.success("API 密钥已撤销，A2A 服务已关闭");
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "撤销 API 密钥失败");
    } finally {
      setKeySaving(false);
    }
  };

  const busy = loading || configSaving || keySaving;

  return (
    <>
      <Card>
        <CardHeader>
          <CardTitle>A2A 服务</CardTitle>
          <CardDescription>
            遵循标准 A2A v1.0 协议，通过 JSON-RPC + SSE 向外部客户端开放智能体，仅支持文本消息。
          </CardDescription>
        </CardHeader>
        <CardContent className="flex flex-col gap-6">
          <div className="rounded-lg border border-destructive/30 bg-destructive/5 p-3">
            <p className="text-sm text-destructive">
              A2A 会话默认使用无限制模式，与定时任务一样无人值守。持有 API Key 的外部客户端可直接执行智能体已启用的全部工具，不会触发人工审批，请仅向受信任系统开放。
            </p>
          </div>

          <div className="flex items-start justify-between gap-6 border-b pb-6">
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="a2a-enabled" className="text-sm font-medium">启用 A2A 服务</Label>
              <p className="text-sm text-muted-foreground">默认关闭，启用前需要先生成全局 API 密钥。</p>
            </div>
            <Switch
              id="a2a-enabled"
              checked={config.enabled}
              onCheckedChange={(enabled) => void saveConfig(
                enabled,
                enabled ? "已开启 A2A 服务" : "已关闭 A2A 服务",
              )}
              disabled={busy}
              aria-label="启用 A2A 服务"
            />
          </div>

          <div className="flex flex-col gap-3 border-b pb-6">
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="a2a-public-base-url" className="text-sm font-medium">外部访问地址</Label>
              <p className="text-sm text-muted-foreground">
                外部客户端访问本服务的公共基础地址，用于生成 AgentCard 和 JSON-RPC 端点。
              </p>
            </div>
            <div className="flex flex-col gap-2 sm:flex-row">
              <Input
                id="a2a-public-base-url"
                type="url"
                value={publicBaseUrl}
                onChange={(event) => setPublicBaseUrl(event.target.value)}
                placeholder="https://example.com"
                autoComplete="off"
                spellCheck={false}
                disabled={busy}
              />
              <Button
                type="button"
                variant="outline"
                className="shrink-0"
                disabled={busy}
                onClick={() => void saveConfig(config.enabled, "外部访问地址已保存")}
              >
                {configSaving && <Loader2 className="animate-spin" />}
                {configSaving ? "保存中..." : "保存地址"}
              </Button>
            </div>
          </div>

          <div className="flex flex-col gap-4 border-b pb-6">
            <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
              <div className="flex flex-col gap-1.5">
                <div className="flex items-center gap-2">
                  <Label className="text-sm font-medium">全局 API 密钥</Label>
                  <Badge variant={config.apiKeyConfigured ? "secondary" : "outline"}>
                    {config.apiKeyConfigured ? "已配置" : "未配置"}
                  </Badge>
                </div>
                <p className="text-sm text-muted-foreground">
                  所有智能体共用一个密钥，外部客户端请求时需携带此密钥。
                </p>
              </div>
              <div className="flex shrink-0 flex-wrap gap-2">
                {config.apiKeyConfigured ? (
                  <>
                    <Button
                      type="button"
                      variant="outline"
                      disabled={busy}
                      onClick={() => setResetConfirmOpen(true)}
                    >
                      <RefreshCw />
                      重置密钥
                    </Button>
                    <Button
                      type="button"
                      variant="destructive"
                      disabled={busy}
                      onClick={() => setRevokeConfirmOpen(true)}
                    >
                      <Trash2 />
                      撤销密钥
                    </Button>
                  </>
                ) : (
                  <Button
                    type="button"
                    variant="outline"
                    disabled={busy}
                    onClick={() => void handleGenerateKey(false)}
                  >
                    {keySaving ? <Loader2 className="animate-spin" /> : <KeyRound />}
                    {keySaving ? "生成中..." : "生成密钥"}
                  </Button>
                )}
              </div>
            </div>
            {config.apiKeyConfigured ? (
              <div className="flex flex-col gap-2 rounded-lg border p-3 text-sm sm:flex-row sm:flex-wrap sm:gap-x-6">
                <div>
                  <span className="text-muted-foreground">密钥前缀：</span>
                  <code className="font-mono">{config.apiKeyPrefix || "—"}</code>
                </div>
                <div>
                  <span className="text-muted-foreground">创建时间：</span>
                  {config.apiKeyCreatedAt !== null
                    ? new Date(config.apiKeyCreatedAt).toLocaleString("zh-CN")
                    : "—"}
                </div>
              </div>
            ) : (
              <p className="text-sm text-muted-foreground">生成后仅展示一次完整密钥，请妥善保存。</p>
            )}
          </div>

          <section>
            <h3 className="text-sm font-medium">智能体接入地址</h3>
            <p className="mt-1.5 text-sm text-muted-foreground">
              每个智能体均提供 AgentCard 发现地址和 JSON-RPC 调用地址。
            </p>
            {loading ? (
              <p className="mt-3 text-sm text-muted-foreground">加载中...</p>
            ) : config.agents.length === 0 ? (
              <p className="mt-3 text-sm text-muted-foreground">暂无智能体</p>
            ) : (
              <div className="mt-3 flex flex-col gap-3">
                {config.agents.map((agent) => <AgentEndpoint key={agent.agentId} agent={agent} />)}
              </div>
            )}
          </section>
        </CardContent>
      </Card>

      <AlertDialog
        open={resetConfirmOpen}
        onOpenChange={(open) => {
          if (!keySaving) setResetConfirmOpen(open);
        }}
      >
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>确认重置 API 密钥</AlertDialogTitle>
            <AlertDialogDescription>
              重置后原密钥将立即失效，使用原密钥的外部客户端需要更新配置。新密钥仅展示一次，确定继续吗？
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel disabled={keySaving}>取消</AlertDialogCancel>
            <AlertDialogAction
              disabled={keySaving}
              onClick={(event) => {
                event.preventDefault();
                void handleGenerateKey(true);
              }}
            >
              {keySaving ? "重置中..." : "确认重置"}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>

      <AlertDialog
        open={revokeConfirmOpen}
        onOpenChange={(open) => {
          if (!keySaving) setRevokeConfirmOpen(open);
        }}
      >
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>确认撤销 API 密钥</AlertDialogTitle>
            <AlertDialogDescription>
              撤销后密钥将立即失效，A2A 服务也会同时关闭。确定继续吗？
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel disabled={keySaving}>取消</AlertDialogCancel>
            <AlertDialogAction
              variant="destructive"
              disabled={keySaving}
              onClick={(event) => {
                event.preventDefault();
                void handleRevokeKey();
              }}
            >
              {keySaving ? "撤销中..." : "确认撤销"}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>

      <Dialog
        open={generatedKey !== null}
        onOpenChange={(open) => {
          if (!open) setGeneratedKey(null);
        }}
      >
        <DialogContent className="sm:max-w-xl">
          <DialogHeader>
            <DialogTitle>保存新的 API 密钥</DialogTitle>
            <DialogDescription>完整密钥仅在本次生成后展示，请立即复制并妥善保存。</DialogDescription>
          </DialogHeader>
          {generatedKey && (
            <div className="rounded-lg border bg-muted p-3">
              <code className="block break-all font-mono text-sm select-all">{generatedKey.apiKey}</code>
            </div>
          )}
          <p className="text-sm text-destructive">关闭此对话框后，将无法再次查看完整密钥。</p>
          <DialogFooter className="sm:justify-between">
            <Button
              type="button"
              variant="outline"
              disabled={!generatedKey}
              onClick={() => {
                if (generatedKey) void copyText(generatedKey.apiKey, "API 密钥");
              }}
            >
              <Copy />
              复制密钥
            </Button>
            <Button type="button" onClick={() => setGeneratedKey(null)}>我已保存</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}
