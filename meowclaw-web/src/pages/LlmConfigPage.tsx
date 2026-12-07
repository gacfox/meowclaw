import { useState, useEffect, useCallback } from "react";
import type { LlmDTO, LlmTestResultDTO, RetryPolicyRequest, RetryStrategy } from "@/types";
import { listLlms, createLlm, updateLlm, deleteLlm as apiDeleteLlm, testLlm } from "@/services/llm";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { BUILTIN_REASONING_EFFORTS, normalizeReasoningEffortOptions } from "@/lib/reasoningEffort";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Badge } from "@/components/ui/badge";
import {
  Dialog,
  DialogContent,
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
import { Plus, Pencil, Trash2, Copy, Eye, EyeOff, Globe, Cpu, RefreshCw, Play } from "lucide-react";
import { toast } from "sonner";

const CAPABILITY_OPTIONS = [
  { value: "vision", label: "Vision" },
  { value: "tool", label: "Tool Calling" },
  { value: "reasoning", label: "Reasoning" },
] as const;

type Capability = (typeof CAPABILITY_OPTIONS)[number]["value"];

interface LlmFormData {
  name: string;
  endpointUrl: string;
  sk: string;
  model: string;
  maxTokens: string;
  contextLength: string;
  temperature: string;
  capabilities: Capability[];
  reasoningEffortOptions: string;
  retryStrategy: RetryStrategy;
  maxRetries: string;
  fixedDelaySeconds: string;
  maxBackoffSeconds: string;
}

const emptyForm: LlmFormData = { name: "", endpointUrl: "", sk: "", model: "", maxTokens: "", contextLength: "", temperature: "", capabilities: [], reasoningEffortOptions: "", retryStrategy: "NONE", maxRetries: "3", fixedDelaySeconds: "1", maxBackoffSeconds: "30" };

function parseCapabilities(raw: string | null): Capability[] {
  if (!raw) return [];
  return raw.split(",").map((s) => s.trim()).filter((s): s is Capability => CAPABILITY_OPTIONS.some((o) => o.value === s));
}

function capabilitiesToString(caps: Capability[]): string {
  return caps.join(",");
}

function buildRetryPolicy(form: LlmFormData): RetryPolicyRequest {
  if (form.retryStrategy === "NONE") {
    return { strategy: "NONE" };
  }
  if (!/^\d+$/.test(form.maxRetries.trim())) {
    throw new Error("最大重试次数必须是非负整数");
  }
  const maxRetries = Number(form.maxRetries);
  if (!Number.isSafeInteger(maxRetries) || maxRetries > 2147483647) {
    throw new Error("最大重试次数超出支持范围");
  }
  const decimalPattern = /^(?:\d+(?:\.\d*)?|\.\d+)$/;
  if (form.retryStrategy === "FIXED") {
    const fixedDelaySeconds = form.fixedDelaySeconds.trim();
    if (!decimalPattern.test(fixedDelaySeconds)) {
      throw new Error("固定重试间隔必须是非负十进制秒数");
    }
    return { strategy: "FIXED", maxRetries, fixedDelaySeconds };
  }
  const maxBackoffSeconds = form.maxBackoffSeconds.trim();
  if (!decimalPattern.test(maxBackoffSeconds)) {
    throw new Error("指数退避上限必须是非负十进制秒数");
  }
  return { strategy: "EXPONENTIAL", maxRetries, maxBackoffSeconds };
}

export function LlmConfigPage() {
  const [llms, setLlms] = useState<LlmDTO[]>([]);
  const [loading, setLoading] = useState(true);
  const [visibleSks, setVisibleSks] = useState<Set<number>>(new Set());

  const fetchLlms = useCallback(async () => {
    setLoading(true);
    try {
      const list = await listLlms();
      setLlms(list);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    fetchLlms();
  }, [fetchLlms]);

  const toggleSk = (id: number) => {
    setVisibleSks((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const maskSk = (sk: string | null) => {
    if (!sk) return "未设置";
    if (sk.length <= 8) return "****";
    return sk.slice(0, 4) + "****" + sk.slice(-4);
  };

  // Create / Edit dialog
  const [dialogOpen, setDialogOpen] = useState(false);
  const [editing, setEditing] = useState<LlmDTO | null>(null);
  const [form, setForm] = useState<LlmFormData>(emptyForm);
  const [saving, setSaving] = useState(false);
  const [activeTab, setActiveTab] = useState("basic");
  const [effortToAdd, setEffortToAdd] = useState<string>("medium");
  const [testing, setTesting] = useState(false);
  const [testResult, setTestResult] = useState<LlmTestResultDTO | null>(null);

  const openCreate = () => {
    setEditing(null);
    setActiveTab("basic");
    setForm(emptyForm);
    setTestResult(null);
    setDialogOpen(true);
  };

  const openEdit = (llm: LlmDTO) => {
    setEditing(llm);
    setActiveTab("basic");
    setForm({
      name: llm.name,
      endpointUrl: llm.endpointUrl,
      sk: llm.sk ?? "",
      model: llm.model,
      maxTokens: llm.maxTokens?.toString() ?? "",
      contextLength: llm.contextLength?.toString() ?? "",
      temperature: llm.temperature != null ? (llm.temperature / 100).toString() : "",
      capabilities: parseCapabilities(llm.capabilities),
      reasoningEffortOptions: llm.reasoningEffortOptions ?? "",
      retryStrategy: llm.retryPolicy.strategy,
      maxRetries: llm.retryPolicy.maxRetries.toString(),
      fixedDelaySeconds: llm.retryPolicy.fixedDelaySeconds ?? "1",
      maxBackoffSeconds: llm.retryPolicy.maxBackoffSeconds ?? "30",
    });
    setTestResult(null);
    setDialogOpen(true);
  };

  const toggleCapability = (cap: Capability) => {
    setForm((prev) => ({
      ...prev,
      capabilities: prev.capabilities.includes(cap)
        ? prev.capabilities.filter((c) => c !== cap)
        : [...prev.capabilities, cap],
    }));
  };

  const addReasoningEffort = () => {
    try {
      const options = form.reasoningEffortOptions.trim()
        ? normalizeReasoningEffortOptions(form.reasoningEffortOptions)
        : [];
      if (!options.includes(effortToAdd)) {
        options.push(effortToAdd);
      }
      setForm({ ...form, reasoningEffortOptions: JSON.stringify(options) });
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "思考强度可选项格式错误");
    }
  };

  const handleTest = async () => {
    setTesting(true);
    setTestResult(null);
    try {
      const result = await testLlm({
        endpointUrl: form.endpointUrl.trim(),
        sk: form.sk || undefined,
        model: form.model.trim(),
      });
      setTestResult(result);
    } catch (err) {
      setTestResult({
        success: false,
        content: null,
        durationMs: null,
        errorMessage: err instanceof Error ? err.message : "请求失败",
      });
    } finally {
      setTesting(false);
    }
  };

  const handleSave = async () => {
    if (!form.name.trim() || !form.endpointUrl.trim() || !form.model.trim()) {
      setActiveTab("basic");
      toast.error("请完整填写配置名称、端点 URL 和模型");
      return;
    }
    setSaving(true);
    try {
      const data = {
        name: form.name,
        endpointUrl: form.endpointUrl,
        sk: form.sk || undefined,
        model: form.model,
        maxTokens: form.maxTokens ? parseInt(form.maxTokens) : undefined,
        contextLength: form.contextLength ? parseInt(form.contextLength) : undefined,
        temperature: form.temperature ? Math.round(parseFloat(form.temperature) * 100) : undefined,
        capabilities: form.capabilities.length > 0 ? capabilitiesToString(form.capabilities) : undefined,
        reasoningEffortOptions: form.reasoningEffortOptions.trim()
          ? JSON.stringify(normalizeReasoningEffortOptions(form.reasoningEffortOptions))
          : "",
        retryPolicy: buildRetryPolicy(form),
      };
      if (editing) {
        await updateLlm(editing.id, data);
      } else {
        await createLlm(data);
      }
      await fetchLlms();
      setDialogOpen(false);
    } catch (err) {
      if (err instanceof Error) {
        if (err.message.includes("重试") || err.message.includes("退避")) {
          setActiveTab("retry");
        } else if (err.message.includes("思考强度")) {
          setActiveTab("generation");
        }
      }
      toast.error(err instanceof Error ? err.message : "保存失败");
    } finally {
      setSaving(false);
    }
  };

  // Delete dialog
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [deleting, setDeleting] = useState<LlmDTO | null>(null);

  const openDelete = (llm: LlmDTO) => {
    setDeleting(llm);
    setDeleteOpen(true);
  };

  const handleDelete = async () => {
    if (!deleting) return;
    try {
      await apiDeleteLlm(deleting.id);
      await fetchLlms();
      setDeleteOpen(false);
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "删除失败");
    }
  };

  // Copy dialog
  const [copyDialogOpen, setCopyDialogOpen] = useState(false);
  const [copyingLlm, setCopyingLlm] = useState<LlmDTO | null>(null);
  const [copyName, setCopyName] = useState("");
  const [copySaving, setCopySaving] = useState(false);

  const openCopy = (llm: LlmDTO) => {
    setCopyingLlm(llm);
    setCopyName(`${llm.name}(复制)`);
    setCopyDialogOpen(true);
  };

  const handleCopy = async () => {
    if (!copyingLlm || !copyName.trim()) return;
    setCopySaving(true);
    try {
      await createLlm({
        name: copyName.trim(),
        endpointUrl: copyingLlm.endpointUrl,
        sk: copyingLlm.sk ?? undefined,
        model: copyingLlm.model,
        maxTokens: copyingLlm.maxTokens ?? undefined,
        contextLength: copyingLlm.contextLength ?? undefined,
        temperature: copyingLlm.temperature ?? undefined,
        capabilities: copyingLlm.capabilities ?? undefined,
        reasoningEffortOptions: copyingLlm.reasoningEffortOptions ?? undefined,
        retryPolicy: {
          strategy: copyingLlm.retryPolicy.strategy,
          maxRetries: copyingLlm.retryPolicy.maxRetries,
          fixedDelaySeconds: copyingLlm.retryPolicy.fixedDelaySeconds ?? undefined,
          maxBackoffSeconds: copyingLlm.retryPolicy.maxBackoffSeconds ?? undefined,
        },
      });
      await fetchLlms();
      setCopyDialogOpen(false);
      toast.success("复制成功");
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "复制失败");
    } finally {
      setCopySaving(false);
    }
  };

  const renderCapabilityBadges = (caps: string | null) => {
    if (!caps) return null;
    const list = caps.split(",").map((s) => s.trim()).filter(Boolean);
    return list.map((cap) => {
      const option = CAPABILITY_OPTIONS.find((o) => o.value === cap);
      return (
        <Badge key={cap} variant="outline" className="text-xs">
          {option?.label ?? cap}
        </Badge>
      );
    });
  };

  return (
    <div className="flex flex-col gap-6">
      <div className="flex items-center justify-between">
        <h1 className="text-2xl font-semibold">大语言模型</h1>
        <div className="flex items-center gap-2">
          <Button onClick={openCreate}>
            <Plus className="mr-1 size-4" />
            添加配置
          </Button>
          <Button variant="outline" size="icon" onClick={fetchLlms} title="刷新" disabled={loading}>
            <RefreshCw className={loading ? "size-4 animate-spin" : "size-4"} />
          </Button>
        </div>
      </div>

      {loading ? (
        <div className="py-8 text-center text-muted-foreground">加载中...</div>
      ) : llms.length === 0 ? (
        <div className="py-8 text-center text-muted-foreground">暂无配置，点击「添加配置」创建</div>
      ) : (
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {llms.map((llm) => (
            <Card key={llm.id}>
              <CardHeader className="flex flex-row items-start justify-between space-y-0 pb-2">
                <div className="flex items-center gap-2">
                  <Cpu className="size-4 text-muted-foreground" />
                  <CardTitle className="text-base">{llm.name}</CardTitle>
                </div>
                <div className="flex gap-1">
                  <Button variant="ghost" size="icon-sm" onClick={() => openEdit(llm)}>
                    <Pencil className="size-4" />
                  </Button>
                  <Button variant="ghost" size="icon-sm" onClick={() => openCopy(llm)} title="复制">
                    <Copy className="size-4" />
                  </Button>
                  <Button variant="ghost" size="icon-sm" onClick={() => openDelete(llm)}>
                    <Trash2 className="size-4 text-destructive" />
                  </Button>
                </div>
              </CardHeader>
              <CardContent className="flex flex-col gap-2 text-sm">
                <div className="flex items-center gap-2">
                  <Badge variant="secondary">{llm.model}</Badge>
                  {renderCapabilityBadges(llm.capabilities)}
                </div>
                <div className="flex items-center gap-1 text-muted-foreground">
                  <Globe className="size-3" />
                  <span className="truncate">{llm.endpointUrl}</span>
                </div>
                <div className="flex items-center gap-1">
                  <span className="text-muted-foreground">SK:</span>
                  <code className="text-xs">
                    {visibleSks.has(llm.id) ? (llm.sk ?? "未设置") : maskSk(llm.sk)}
                  </code>
                  <Button variant="ghost" size="icon-xs" onClick={() => toggleSk(llm.id)}>
                    {visibleSks.has(llm.id) ? <EyeOff className="size-3" /> : <Eye className="size-3" />}
                  </Button>
                </div>
                {(llm.maxTokens || llm.contextLength || llm.temperature != null) && (
                  <div className="flex gap-3 text-xs text-muted-foreground">
                    {llm.contextLength && <span>上下文长度: {llm.contextLength}</span>}
                    {llm.maxTokens && <span>最大输出长度: {llm.maxTokens}</span>}
                    {llm.temperature != null && <span>温度: {(llm.temperature / 100).toFixed(2)}</span>}
                  </div>
                )}
              </CardContent>
            </Card>
          ))}
        </div>
      )}

      {/* Create / Edit Dialog */}
      <Dialog open={dialogOpen} onOpenChange={setDialogOpen}>
        <DialogContent className="flex max-h-[85vh] flex-col overflow-hidden sm:max-w-2xl">
          <DialogHeader className="shrink-0">
            <DialogTitle>{editing ? "编辑配置" : "添加配置"}</DialogTitle>
          </DialogHeader>
          <Tabs value={activeTab} onValueChange={setActiveTab} className="min-h-0 flex-1">
            <TabsList className="grid w-full shrink-0 grid-cols-3">
              <TabsTrigger value="basic">基本配置</TabsTrigger>
              <TabsTrigger value="generation">生成与能力</TabsTrigger>
              <TabsTrigger value="retry">重试策略</TabsTrigger>
            </TabsList>
            <div className="min-h-0 flex-1 overflow-y-auto pr-1">
              <TabsContent value="basic" className="flex flex-col gap-4 pt-2">
                <div className="flex flex-col gap-2">
                  <Label>配置名称</Label>
                  <Input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} />
                </div>
                <div className="flex flex-col gap-2">
                  <Label>端点 URL</Label>
                  <Input value={form.endpointUrl} onChange={(e) => setForm({ ...form, endpointUrl: e.target.value })} placeholder="https://api.openai.com/v1/chat/completions" />
                </div>
                <div className="flex flex-col gap-2">
                  <Label>API 密钥 (SK)</Label>
                  <Input type="password" value={form.sk} onChange={(e) => setForm({ ...form, sk: e.target.value })} />
                </div>
                <div className="flex flex-col gap-2">
                  <Label>模型</Label>
                  <Input value={form.model} onChange={(e) => setForm({ ...form, model: e.target.value })} placeholder="gpt-4o" />
                </div>
                <div className="flex flex-col gap-2">
                  <div>
                    <Button
                      variant="outline"
                      type="button"
                      onClick={handleTest}
                      disabled={testing || saving || !form.endpointUrl.trim() || !form.model.trim()}
                    >
                      {testing ? "测试中..." : "测试模型"}
                      <Play className="ml-1 size-4" />
                    </Button>
                  </div>
                  {testResult && (
                    <div className={`text-sm ${testResult.success ? "text-primary" : "text-destructive"}`}>
                      {testResult.success ? (
                        <div className="flex flex-col gap-1">
                          <span>测试成功{testResult.durationMs != null ? `，耗时 ${testResult.durationMs} ms` : ""}</span>
                          {testResult.content && (
                            <div className="max-h-24 overflow-y-auto whitespace-pre-wrap break-words rounded bg-muted p-2 text-xs text-muted-foreground">
                              {testResult.content}
                            </div>
                          )}
                        </div>
                      ) : (
                        <span className="break-words">测试失败: {testResult.errorMessage}</span>
                      )}
                    </div>
                  )}
                </div>
              </TabsContent>
              <TabsContent value="generation" className="flex flex-col gap-4 pt-2">
                <div className="grid gap-4 sm:grid-cols-3">
                  <div className="flex flex-col gap-2">
                    <Label>上下文长度</Label>
                    <Input type="number" value={form.contextLength} onChange={(e) => setForm({ ...form, contextLength: e.target.value })} />
                  </div>
                  <div className="flex flex-col gap-2">
                    <Label>最大输出长度</Label>
                    <Input type="number" value={form.maxTokens} onChange={(e) => setForm({ ...form, maxTokens: e.target.value })} />
                  </div>
                  <div className="flex flex-col gap-2">
                    <Label>温度</Label>
                    <Input type="number" step="0.01" min="0" max="2" value={form.temperature} onChange={(e) => setForm({ ...form, temperature: e.target.value })} placeholder="0.70" />
                  </div>
                </div>
                <div className="flex flex-col gap-2">
                  <Label>能力标签</Label>
                  <div className="flex flex-wrap gap-2">
                    {CAPABILITY_OPTIONS.map((opt) => (
                      <Button
                        key={opt.value}
                        type="button"
                        size="sm"
                        variant={form.capabilities.includes(opt.value) ? "default" : "outline"}
                        onClick={() => toggleCapability(opt.value)}
                      >
                        {opt.label}
                      </Button>
                    ))}
                  </div>
                </div>
                <div className="flex flex-col gap-2">
                  <Label>思考强度可选项</Label>
                  <div className="flex gap-2">
                    <Select value={effortToAdd} onValueChange={setEffortToAdd}>
                      <SelectTrigger className="w-40">
                        <SelectValue />
                      </SelectTrigger>
                      <SelectContent>
                        {BUILTIN_REASONING_EFFORTS.map((effort) => (
                          <SelectItem key={effort} value={effort}>{effort}</SelectItem>
                        ))}
                      </SelectContent>
                    </Select>
                    <Button type="button" variant="outline" onClick={addReasoningEffort}>添加</Button>
                  </div>
                  <Textarea
                    rows={2}
                    value={form.reasoningEffortOptions}
                    onChange={(e) => setForm({ ...form, reasoningEffortOptions: e.target.value })}
                    placeholder='["low","medium","high"]，空则不启用；按强度从低到高排列'
                    className="font-mono text-xs"
                  />
                </div>
              </TabsContent>
              <TabsContent value="retry" className="flex flex-col gap-4 pt-2">
                <div className="flex flex-col gap-2">
                  <Label>重试策略</Label>
                  <Select
                    value={form.retryStrategy}
                    onValueChange={(value) => setForm({ ...form, retryStrategy: value as RetryStrategy })}
                  >
                    <SelectTrigger className="w-full">
                      <SelectValue />
                    </SelectTrigger>
                    <SelectContent>
                      <SelectItem value="NONE">不重试</SelectItem>
                      <SelectItem value="FIXED">固定间隔</SelectItem>
                      <SelectItem value="EXPONENTIAL">指数退避</SelectItem>
                    </SelectContent>
                  </Select>
                </div>
                {form.retryStrategy !== "NONE" && (
                  <div className="grid gap-4 sm:grid-cols-2">
                    <div className="flex flex-col gap-2">
                      <Label>最大重试次数</Label>
                      <Input
                        type="number"
                        min="0"
                        step="1"
                        value={form.maxRetries}
                        onChange={(e) => setForm({ ...form, maxRetries: e.target.value })}
                      />
                    </div>
                    {form.retryStrategy === "FIXED" ? (
                      <div className="flex flex-col gap-2">
                        <Label>重试间隔（秒）</Label>
                        <Input
                          type="number"
                          min="0"
                          step="any"
                          value={form.fixedDelaySeconds}
                          onChange={(e) => setForm({ ...form, fixedDelaySeconds: e.target.value })}
                          placeholder="0.001"
                        />
                      </div>
                    ) : (
                      <div className="flex flex-col gap-2">
                        <Label>退避上限（秒）</Label>
                        <Input
                          type="number"
                          min="0"
                          step="any"
                          value={form.maxBackoffSeconds}
                          onChange={(e) => setForm({ ...form, maxBackoffSeconds: e.target.value })}
                          placeholder="30"
                        />
                      </div>
                    )}
                  </div>
                )}

              </TabsContent>
            </div>
          </Tabs>
          <DialogFooter className="shrink-0">
            <Button variant="outline" onClick={() => setDialogOpen(false)}>取消</Button>
            <Button onClick={handleSave} disabled={saving || testing}>
              {saving ? "保存中..." : "保存"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* Delete Dialog */}
      <AlertDialog open={deleteOpen} onOpenChange={setDeleteOpen}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>确认删除</AlertDialogTitle>
            <AlertDialogDescription>
              确定要删除配置「{deleting?.name}」吗？此操作不可撤销。
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>取消</AlertDialogCancel>
            <AlertDialogAction onClick={handleDelete}>删除</AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>

      {/* Copy Dialog */}
      <Dialog open={copyDialogOpen} onOpenChange={setCopyDialogOpen}>
        <DialogContent className="sm:max-w-sm">
          <DialogHeader>
            <DialogTitle>复制配置</DialogTitle>
          </DialogHeader>
          <div className="flex flex-col gap-4">
            <div className="flex flex-col gap-2">
              <Label>新配置名称</Label>
              <Input
                value={copyName}
                onChange={(e) => setCopyName(e.target.value)}
                placeholder="请输入新配置名称"
                autoFocus
              />
            </div>
          </div>
          <DialogFooter>
            <Button variant="outline" onClick={() => setCopyDialogOpen(false)} disabled={copySaving}>
              取消
            </Button>
            <Button onClick={handleCopy} disabled={copySaving || !copyName.trim()}>
              {copySaving ? "复制中..." : "确认"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
