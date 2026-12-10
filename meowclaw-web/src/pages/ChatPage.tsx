import { useState, useEffect, useCallback, useRef } from "react";
import type { Dispatch, SetStateAction } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import type { AgentDTO, ConversationDTO, ChatEventBatchDTO, ChatEventDTO, PageResult, LlmDTO, GuardrailPolicyDTO, ProjectDTO } from "@/types";
import { listAgents } from "@/services/agent";
import { listLlms } from "@/services/llm";
import { listConversations, createConversation, getConversation, deleteConversation, renameConversation, listBatches, chatStream, watchStream, listRunningConversations, stopChat, truncateAfterBatch, waitForTitle, listSidebarGroups, pinConversation, moveConversationToProject, submitInterjection, cancelInterjection } from "@/services/conversation";
import { createProject, updateProject, deleteProject } from "@/services/project";
import { listGuardrailPolicies, setConversationGuardrailPolicy, decideApproval } from "@/services/guardrail";
import { readSelectedAgentId, writeSelectedAgentId } from "@/lib/selectedAgent";
import { useAuthStore } from "@/stores/auth";
import { Button } from "@/components/ui/button";
import {
  AlertDialog, AlertDialogAction, AlertDialogCancel, AlertDialogContent,
  AlertDialogDescription, AlertDialogFooter, AlertDialogHeader, AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { ImagePreviewDialog } from "@/components/ui/image-preview-dialog";
import type { ImagePreviewItem } from "@/components/ui/image-preview-dialog";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Plus, SquarePen, Copy, Pencil, RefreshCw, ArrowUp, ArrowDown, Check, Clock, TriangleAlert, X, Square, ShieldAlert, MoreHorizontal, Folder, FolderPlus, MessagesSquare, Zap, Database } from "lucide-react";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import { Alert, AlertTitle, AlertDescription, AlertAction } from "@/components/ui/alert";
import { motion, AnimatePresence } from "framer-motion";
import { BatchBubble, ConversationTimeline } from "@/components/chat/ChatEventBubble";
import { ChatComposer, type ChatPendingImage } from "@/components/chat/ChatComposer";
import { PendingInterjections, type PendingInterjectionItem } from "@/components/chat/PendingInterjections";
import { parseApprovalContent } from "@/lib/approval";
import type { ApprovalContent } from "@/lib/approval";
import { parseSubagentContent } from "@/lib/subagent";
import type { SubagentContent } from "@/lib/subagent";
import { SubagentDrawer } from "@/components/chat/SubagentDrawer";
import { ConversationSearchDialog } from "@/components/chat/ConversationSearchDialog";
import { defaultReasoningEffort, parseReasoningEffortOptions } from "@/lib/reasoningEffort";
import { readAgentPreferences, writeAgentPreferences } from "@/lib/agentPreferences";
import type { AgentPreferences } from "@/lib/agentPreferences";
import { ConversationItem, ConversationGroupHeader, ProjectRow } from "@/components/chat/ConversationItem";
import type { ConversationLocation } from "@/components/chat/ConversationItem";
import { toast } from "sonner";

const DELTA_FLUSH_INTERVAL_MS = 200;

/**
 * 将项目绝对路径转换为工作区内的相对路径。
 * 项目路径不在工作区内或为绝对路径越界时返回空字符串，由工作区页面回退到根目录。
 */
function toWorkspaceRelativePath(workspaceFolder: string | null | undefined, path: string | null): string {
  const target = (path ?? "").trim().replace(/\\/g, "/").replace(/\/+$/, "");
  const root = (workspaceFolder ?? "").trim().replace(/\\/g, "/").replace(/\/+$/, "");
  if (!target) return "";
  const absolute = /^[a-zA-Z]:\//.test(target) || target.startsWith("/");
  if (!root) return absolute ? "" : target;
  const lowerRoot = root.toLowerCase();
  const lowerTarget = target.toLowerCase();
  if (lowerTarget === lowerRoot) return "";
  if (lowerTarget.startsWith(lowerRoot + "/")) return target.slice(root.length + 1);
  return absolute ? "" : target;
}

interface StreamStep {
  type: "thinking" | "content" | "tool_call" | "approval" | "user_message";
  content?: string;
  toolCallId?: string;
  name?: string;
  args?: string;
  result?: string;
  approval?: ApprovalContent | null;
  subagent?: SubagentContent | null;
}

interface PendingDelta {
  type: "thinking" | "content";
  content: string;
}

interface PendingApproval {
  toolCallId: string;
  toolName: string;
  toolArguments: string;
  policyName?: string;
  childConversationId?: number | null;
}

function approvalArgsPreview(toolArguments: string): string {
  try {
    const obj = JSON.parse(toolArguments);
    if (typeof obj.command === "string") return `command: ${obj.command}`;
    if (typeof obj.path === "string") return `path: ${obj.path}`;
    return toolArguments;
  } catch {
    return toolArguments;
  }
}

function StreamBubble({ steps, thinking, onOpenSubagent }: { steps: StreamStep[]; thinking?: boolean; onOpenSubagent?: (childConversationId: number, description?: string) => void }) {
  return <ConversationTimeline entries={steps} running thinking={thinking} onOpenSubagent={onOpenSubagent} />;
}

export function ChatPage() {
  const { user } = useAuthStore();
  const [searchParams, setSearchParams] = useSearchParams();
  const navigate = useNavigate();
  const initialHandledRef = useRef(false);
  const initialSearchParamsRef = useRef(searchParams);
  const [agents, setAgents] = useState<AgentDTO[]>([]);
  const [selectedAgentId, setSelectedAgentId] = useState<number | null>(null);
  const [conversations, setConversations] = useState<ConversationDTO[]>([]);
  const [hasMoreConvos, setHasMoreConvos] = useState(true);
  const [convoPage, setConvoPage] = useState(1);
  const [loadingConvos, setLoadingConvos] = useState(false);
  const [loadingMoreConvos, setLoadingMoreConvos] = useState(false);
  const [selectedConvoId, setSelectedConvoId] = useState<number | null>(null);
  const [draftProjectId, setDraftProjectId] = useState<number | null>(null);
  const [batches, setBatches] = useState<ChatEventBatchDTO[]>([]);
  const [loadingBatches, setLoadingBatches] = useState(false);

  const [input, setInput] = useState("");
  const [pendingInterjections, setPendingInterjections] = useState<Record<number, PendingInterjectionItem[]>>({});
  const [generatingTitleId, setGeneratingTitleId] = useState<number | null>(null);
  const [optimisticContent, setOptimisticContent] = useState<string | null>(null);
  const [optimisticImages, setOptimisticImages] = useState<string[]>([]);
  const [pendingImages, setPendingImages] = useState<ChatPendingImage[]>([]);
  const [llms, setLlms] = useState<LlmDTO[]>([]);
  const [agentPreferencesMap, setAgentPreferencesMap] = useState<Record<number, AgentPreferences>>({});
  const [streamSteps, setStreamSteps] = useState<StreamStep[]>([]);
  const streamContent = streamSteps.filter((step) => step.type === "content").at(-1)?.content ?? "";
  const setStreamContent: Dispatch<SetStateAction<string>> = (update) => {
    setStreamSteps((prev) => {
      const last = prev[prev.length - 1];
      const current = last?.type === "content" ? last.content ?? "" : "";
      const content = typeof update === "function" ? update(current) : update;
      if (last?.type === "content") {
        const updated = [...prev];
        updated[updated.length - 1] = { ...last, content };
        return updated;
      }
      return content ? [...prev, { type: "content", content }] : prev;
    });
  };
  const [streamError, setStreamError] = useState<string | null>(null);
  const [showJumpToLatest, setShowJumpToLatest] = useState(false);
  const [mobileConvoOpen, setMobileConvoOpen] = useState(false);
  const [streamConvoId, setStreamConvoId] = useState<number | null>(null);
  const [runningConvoIds, setRunningConvoIds] = useState<Set<number>>(new Set());
  const [contextStatusMap, setContextStatusMap] = useState<Record<number, "NORMAL" | "LOW" | "VERY_LOW">>({});
  const [contextUsageMap, setContextUsageMap] = useState<Record<number, { promptTokens: number; contextLength: number | null }>>({});
  const [dismissedStatusMap, setDismissedStatusMap] = useState<Record<number, boolean>>({});
  const [deleteTargetId, setDeleteTargetId] = useState<number | null>(null);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [editingBatchId, setEditingBatchId] = useState<number | null>(null);
  const [editDraft, setEditDraft] = useState("");
  const [renamingId, setRenamingId] = useState<number | null>(null);
  const [renameDraft, setRenameDraft] = useState("");
  const [stopping, setStopping] = useState(false);
  const [subagentView, setSubagentView] = useState<{ id: number; description?: string } | null>(null);
  const [previewImage, setPreviewImage] = useState<ImagePreviewItem | null>(null);
  const [policies, setPolicies] = useState<GuardrailPolicyDTO[]>([]);
  const [pendingApprovals, setPendingApprovals] = useState<PendingApproval[]>([]);
  const [decidingApproval, setDecidingApproval] = useState(false);
  const [pinnedConvs, setPinnedConvs] = useState<ConversationDTO[]>([]);
  const [projects, setProjects] = useState<ProjectDTO[]>([]);
  const [collapsedGroups, setCollapsedGroups] = useState<Record<string, boolean>>(() => {
    try {
      return JSON.parse(localStorage.getItem("meowclaw_sidebar_collapsed") ?? "{}");
    } catch {
      return {};
    }
  });
  const [projectDialogOpen, setProjectDialogOpen] = useState(false);
  const [projectNameDraft, setProjectNameDraft] = useState("");
  const [projectPathDraft, setProjectPathDraft] = useState("");
  const [editingProject, setEditingProject] = useState<ProjectDTO | null>(null);
  const [deleteProjectTarget, setDeleteProjectTarget] = useState<ProjectDTO | null>(null);

  const messagesEndRef = useRef<HTMLDivElement>(null);
  const messagesContainerRef = useRef<HTMLDivElement>(null);
  const followOutputRef = useRef(true);
  const pendingDeltasRef = useRef<PendingDelta[]>([]);
  const deltaFlushTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const convoListRef = useRef<HTMLDivElement>(null);
  const abortRef = useRef<AbortController | null>(null);
  const creatingConvoRef = useRef(false);
  const editTextareaRef = useRef<HTMLTextAreaElement>(null);
  const composerTextareaRef = useRef<HTMLTextAreaElement>(null);
  const selectedConvoIdRef = useRef<number | null>(null);
  const streamConvoIdRef = useRef<number | null>(null);
  const runningConvoIdsRef = useRef<Set<number>>(new Set());

  useEffect(() => {
    selectedConvoIdRef.current = selectedConvoId;
  }, [selectedConvoId]);

  useEffect(() => {
    streamConvoIdRef.current = streamConvoId;
  }, [streamConvoId]);

  useEffect(() => {
    runningConvoIdsRef.current = runningConvoIds;
  }, [runningConvoIds]);

  const currentConvo = conversations.find((c) => c.id === selectedConvoId)
    ?? pinnedConvs.find((c) => c.id === selectedConvoId)
    ?? projects.flatMap((p) => p.conversations ?? []).find((c) => c.id === selectedConvoId);
  const currentAgent = agents.find((a) => a.id === (currentConvo?.agentId ?? selectedAgentId)) ?? null;
  const currentLlm = currentAgent ? llms.find((l) => l.id === currentAgent.llmId) : undefined;
  const canVision = (currentLlm?.capabilities ?? "").split(",").map((s) => s.trim()).includes("vision");
  const effortOptions = parseReasoningEffortOptions(currentLlm?.reasoningEffortOptions);
  const currentPreferences = selectedAgentId != null
    ? agentPreferencesMap[selectedAgentId] ?? readAgentPreferences(selectedAgentId)
    : {};
  const selectedEffort = currentPreferences.reasoningEffort;
  const reasoningEffort = selectedEffort && effortOptions.includes(selectedEffort)
    ? selectedEffort
    : defaultReasoningEffort(effortOptions);
  const preferredPolicyId = currentConvo?.type !== "SCHEDULED" ? currentPreferences.guardrailPolicyId : undefined;
  const currentGuardrailPolicyId = preferredPolicyId != null && policies.some((p) => p.id === preferredPolicyId)
    ? preferredPolicyId
    : currentConvo?.guardrailPolicyId ?? undefined;
  const isCurrentConvoRunning = selectedConvoId != null
    && (streamConvoId === selectedConvoId || runningConvoIds.has(selectedConvoId));

  const handleAgentChange = useCallback((agentId: number) => {
    setSelectedAgentId(agentId);
    writeSelectedAgentId(agentId);
  }, []);

  useEffect(() => {
    listAgents().then((list) => {
      setAgents(list);
      const agentIdParam = initialSearchParamsRef.current.get("agentId");
      const urlAgentId = agentIdParam ? Number(agentIdParam) : null;
      const cachedAgentId = readSelectedAgentId();
      const validAgentId = urlAgentId != null && list.some((a) => a.id === urlAgentId)
        ? urlAgentId
        : cachedAgentId != null && list.some((a) => a.id === cachedAgentId)
          ? cachedAgentId
          : list[0]?.id ?? null;
      setSelectedAgentId(validAgentId);
      if (validAgentId != null) writeSelectedAgentId(validAgentId);
    });
    listLlms().then(setLlms).catch(() => {});
    listGuardrailPolicies().then(setPolicies).catch(() => {});
  }, []);

  useEffect(() => {
    const handleAgentSwitchKey = (event: KeyboardEvent) => {
      if (event.key !== "Tab" || !event.shiftKey || event.ctrlKey || event.altKey || event.metaKey
        || agents.length < 2) {
        return;
      }
      const target = event.target;
      if (target instanceof Element
        && target.closest('[role="dialog"], [role="alertdialog"], [role="listbox"], [role="menu"]')) {
        return;
      }
      event.preventDefault();
      if (event.repeat) return;
      const currentIndex = agents.findIndex((agent) => agent.id === selectedAgentId);
      const nextAgent = agents[(currentIndex + 1) % agents.length];
      handleAgentChange(nextAgent.id);
    };
    window.addEventListener("keydown", handleAgentSwitchKey);
    return () => window.removeEventListener("keydown", handleAgentSwitchKey);
  }, [agents, selectedAgentId, handleAgentChange]);

  const refreshRunningConversations = useCallback(async () => {
    try {
      const ids = await listRunningConversations();
      const merged = new Set(ids);
      const attached = streamConvoIdRef.current;
      if (attached != null) merged.add(attached);
      const finishedIds = [...runningConvoIdsRef.current].filter((id) => !merged.has(id));
      runningConvoIdsRef.current = merged;
      setRunningConvoIds(merged);
      if (finishedIds.length > 0) {
        setPendingInterjections((previous) => {
          const next = { ...previous };
          for (const convoId of finishedIds) next[convoId] = [];
          return next;
        });
      }
      for (const convoId of finishedIds) {
        setGeneratingTitleId(convoId);
        waitForTitle(convoId).then((title) => {
          setGeneratingTitleId((prev) => (prev === convoId ? null : prev));
          if (title) {
            patchConversation(convoId, { title });
          }
        });
      }
      const selectedId = selectedConvoIdRef.current;
      if (selectedId != null) {
        const currentBatches = await listBatches(selectedId);
        if (selectedConvoIdRef.current !== selectedId) return;
        const runningBatch = currentBatches.find((batch) => batch.status === "RUNNING");
        if (runningBatch && streamConvoIdRef.current !== selectedId) {
          void attachWatch(selectedId, runningBatch);
        } else {
          setBatches(currentBatches);
        }
      }
    } catch { /* 忽略轮询失败 */ }
  }, []);

  useEffect(() => {
    refreshRunningConversations();
  }, [refreshRunningConversations]);

  const hasRunningSubagent = batches.some((batch) => batch.events.some((event) => (
    event.type === "subagent" && parseSubagentContent(event.content)?.status === "running"
  )));
  const hasRunningConvos = runningConvoIds.size > 0 || hasRunningSubagent;
  useEffect(() => {
    if (!hasRunningConvos) return;
    const timer = setInterval(refreshRunningConversations, 3000);
    return () => clearInterval(timer);
  }, [hasRunningConvos, refreshRunningConversations]);

  function clearPendingStreamDeltas() {
    if (deltaFlushTimerRef.current != null) {
      clearTimeout(deltaFlushTimerRef.current);
      deltaFlushTimerRef.current = null;
    }
    pendingDeltasRef.current = [];
  }

  function addPendingInterjection(convoId: number, id: string, content: string) {
    setPendingInterjections((previous) => {
      const current = previous[convoId] ?? [];
      if (current.some((item) => item.id === id)) return previous;
      return { ...previous, [convoId]: [...current, { id, content }] };
    });
  }

  function removePendingInterjection(convoId: number, id: string) {
    setPendingInterjections((previous) => ({
      ...previous,
      [convoId]: (previous[convoId] ?? []).filter((item) => item.id !== id),
    }));
  }

  function flushStreamDeltas() {
    if (deltaFlushTimerRef.current != null) {
      clearTimeout(deltaFlushTimerRef.current);
    }
    deltaFlushTimerRef.current = null;
    const deltas = pendingDeltasRef.current;
    pendingDeltasRef.current = [];
    if (deltas.length === 0) return;
    setStreamSteps((prev) => {
      let next = prev;
      for (const delta of deltas) {
        const last = next[next.length - 1];
        if (last?.type === delta.type) {
          const updated = [...next];
          updated[updated.length - 1] = { ...last, content: (last.content ?? "") + delta.content };
          next = updated;
        } else {
          next = [...next, { type: delta.type, content: delta.content }];
        }
      }
      return next;
    });
  }

  function scheduleDeltaFlush() {
    if (deltaFlushTimerRef.current == null) {
      deltaFlushTimerRef.current = setTimeout(flushStreamDeltas, DELTA_FLUSH_INTERVAL_MS);
    }
  }

  function handleMessagesScroll(e: React.UIEvent<HTMLDivElement>) {
    const el = e.currentTarget;
    const nearBottom = el.scrollHeight - el.scrollTop - el.clientHeight <= 80;
    followOutputRef.current = nearBottom;
    setShowJumpToLatest((prev) => (prev === !nearBottom ? prev : !nearBottom));
  }

  function jumpToLatest() {
    followOutputRef.current = true;
    setShowJumpToLatest(false);
    messagesContainerRef.current?.scrollTo({
      top: messagesContainerRef.current.scrollHeight,
      behavior: "auto",
    });
  }

  const openSubagent = useCallback((id: number, description?: string) => {
    setSubagentView({ id, description });
  }, []);

  const consumeEventStream = async (convoId: number, stream: ReadableStream<Uint8Array>) => {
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
        if (line.startsWith("data:")) {
          const jsonStr = line.slice(5).trim();
          if (!jsonStr || jsonStr === "[DONE]") continue;
          try {
            handleStreamEvent(convoId, JSON.parse(jsonStr) as ChatEventDTO);
          } catch { /* 跳过无法解析的行 */ }
        }
      }
    }
  };

  const finishStream = (convoId: number) => {
    clearPendingStreamDeltas();
    setPendingInterjections((previous) => ({ ...previous, [convoId]: [] }));
    if (streamConvoIdRef.current === convoId) {
      streamConvoIdRef.current = null;
      setStreamConvoId(null);
      setOptimisticContent(null);
      setOptimisticImages([]);
      setStreamContent("");
      setStreamSteps([]);
      setStreamError(null);
      setPendingApprovals([]);
    }
    listBatches(convoId).then((newBatches) => {
      if (selectedConvoIdRef.current === convoId) {
        setBatches(newBatches);
      }
    });
    refreshRunningConversations();
    setGeneratingTitleId(convoId);
    waitForTitle(convoId).then((title) => {
      setGeneratingTitleId(null);
      if (title) {
        patchConversation(convoId, { title });
      }
    });
  };

  const attachWatch = async (convoId: number, runningBatch?: ChatEventBatchDTO) => {
    abortRef.current?.abort();
    clearPendingStreamDeltas();
    followOutputRef.current = true;
    setShowJumpToLatest(false);
    const controller = new AbortController();
    abortRef.current = controller;
    streamConvoIdRef.current = convoId;
    setStreamConvoId(convoId);
    setStreamContent("");
    setStreamSteps([]);
    setStreamError(null);
    setPendingApprovals([]);
    if (runningBatch) {
      const isSubagentResult = runningBatch.type === "SUBAGENT_RESULT";
      setOptimisticContent(isSubagentResult ? null : runningBatch.userContent);
      setOptimisticImages(isSubagentResult ? [] : (runningBatch.attachments ?? []).map((a) => a.url));
    }
    try {
      const stream = await watchStream(convoId, controller.signal);
      await consumeEventStream(convoId, stream);
    } catch (e: unknown) {
      if (e instanceof DOMException && e.name === "AbortError") return;
    }
    if (streamConvoIdRef.current === convoId) {
      finishStream(convoId);
    }
  };

  useEffect(() => {
    const el = editTextareaRef.current;
    if (!el || editingBatchId === null) return;
    el.style.height = "auto";
    const lineHeight = parseFloat(getComputedStyle(el).lineHeight) || 20;
    const maxHeight = lineHeight * 5 + 4;
    const target = Math.min(el.scrollHeight, maxHeight);
    el.style.height = `${target}px`;
    el.style.overflowY = el.scrollHeight > maxHeight ? "auto" : "hidden";
  }, [editDraft, editingBatchId]);

  useEffect(() => {
    const el = composerTextareaRef.current;
    if (!el) return;
    el.style.height = "auto";
    const lineHeight = parseFloat(getComputedStyle(el).lineHeight) || 20;
    const maxHeight = lineHeight * 10 + 4;
    const target = Math.min(el.scrollHeight, maxHeight);
    el.style.height = `${target}px`;
    el.style.overflowY = el.scrollHeight > maxHeight ? "auto" : "hidden";
  }, [input]);

  useEffect(() => {
    if (!selectedAgentId) return;
    setConversations([]);
    setPinnedConvs([]);
    setProjects([]);
    setConvoPage(1);
    setHasMoreConvos(true);
    setSelectedConvoId(null);
    setDraftProjectId(null);
    setBatches([]);
    loadGroups(selectedAgentId);

    const handleUrlConversation = async () => {
      const convoIdParam = searchParams.get("conversationId");
      if (initialHandledRef.current || !convoIdParam) {
        await loadConversations(selectedAgentId, 1, true);
        initialHandledRef.current = true;
        return;
      }
      const urlConvoId = Number(convoIdParam);
      const result = await loadConversations(selectedAgentId, 1, true);
      if (result.list.some((c) => c.id === urlConvoId)) {
        setSelectedConvoId(urlConvoId);
      } else {
        try {
          const convo = await getConversation(urlConvoId);
          if (convo.agentId === selectedAgentId) {
            setConversations((prev) => [convo, ...prev]);
            setSelectedConvoId(convo.id);
          }
        } catch {
          // ignore
        }
      }
      initialHandledRef.current = true;
      setSearchParams({}, { replace: true });
    };
    handleUrlConversation();
  // eslint-disable-next-line react-hooks/exhaustive-deps -- 仅在切换智能体时初始化会话列表，URL 参数只读取首次值
  }, [selectedAgentId]);

  useEffect(() => {
    if (selectedConvoId != null && streamConvoIdRef.current === selectedConvoId) return;
    abortRef.current?.abort();
    clearPendingStreamDeltas();
    followOutputRef.current = true;
    setShowJumpToLatest(false);
    setStreamConvoId(null);
    setOptimisticContent(null);
    setOptimisticImages([]);
    setStreamContent("");
    setStreamSteps([]);
    setStreamError(null);
    setPendingApprovals([]);
    if (!selectedConvoId) {
      setBatches([]);
      return;
    }
    const convoId = selectedConvoId;
    setLoadingBatches(true);
    listBatches(convoId)
      .then((loaded) => {
        setBatches(loaded);
        const runningBatch = loaded.find((b) => b.status === "RUNNING");
        if (runningBatch) {
          setRunningConvoIds((prev) => new Set(prev).add(convoId));
          if (streamConvoIdRef.current !== convoId) {
            void attachWatch(convoId, runningBatch);
          }
        } else {
          setPendingInterjections((previous) => ({ ...previous, [convoId]: [] }));
        }
      })
      .finally(() => setLoadingBatches(false));
  // eslint-disable-next-line react-hooks/exhaustive-deps -- 仅在切换会话时连接一次 watch，重建回调会导致重复连接流
  }, [selectedConvoId]);

  useEffect(() => {
    if (!followOutputRef.current) return;
    const el = messagesContainerRef.current;
    if (el) {
      el.scrollTop = el.scrollHeight;
    }
  }, [batches, streamContent, streamSteps]);

  useEffect(() => () => clearPendingStreamDeltas(), []);

  const loadConversations = useCallback(async (agentId: number, page: number, reset: boolean): Promise<PageResult<ConversationDTO>> => {
    if (reset) {
      setLoadingConvos(true);
    } else {
      setLoadingMoreConvos(true);
    }
    try {
      const result = await listConversations(agentId, page, 20, "CHAT", true);
      if (reset) {
        setConversations(result.list);
      } else {
        setConversations((prev) => {
          const existingIds = new Set(prev.map((c) => c.id));
          return [...prev, ...result.list.filter((c) => !existingIds.has(c.id))];
        });
      }
      setHasMoreConvos(result.list.length >= 20);
      setConvoPage(page);
      return result;
    } finally {
      setLoadingConvos(false);
      setLoadingMoreConvos(false);
    }
  }, []);

  function loadGroups(agentId: number) {
    listSidebarGroups(agentId)
      .then((groups) => {
        setPinnedConvs(groups.pinned);
        setProjects(groups.projects);
      })
      .catch(() => { /* 忽略分组加载失败 */ });
  }

  async function reloadSidebar() {
    if (!selectedAgentId) return;
    await Promise.all([loadGroups(selectedAgentId), loadConversations(selectedAgentId, 1, true)]);
  }

  function toggleGroup(key: string) {
    setCollapsedGroups((prev) => {
      const next = { ...prev, [key]: !prev[key] };
      localStorage.setItem("meowclaw_sidebar_collapsed", JSON.stringify(next));
      return next;
    });
  }

  function patchConversation(id: number, patch: Partial<ConversationDTO>) {
    const apply = (c: ConversationDTO) => (c.id === id ? { ...c, ...patch } : c);
    setConversations((prev) => prev.map(apply));
    setPinnedConvs((prev) => prev.map(apply));
    setProjects((prev) => prev.map((p) => ({ ...p, conversations: p.conversations?.map(apply) ?? null })));
  }

  function removeConversationEverywhere(id: number) {
    setConversations((prev) => prev.filter((c) => c.id !== id));
    setPinnedConvs((prev) => prev.filter((c) => c.id !== id));
    setProjects((prev) => prev.map((p) => ({ ...p, conversations: p.conversations?.filter((c) => c.id !== id) ?? null })));
  }

  async function togglePin(convo: ConversationDTO) {
    try {
      await pinConversation(convo.id, !convo.pinned);
      await reloadSidebar();
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "操作失败");
    }
  }

  async function moveConvoToProject(convoId: number, projectId: number | null) {
    try {
      await moveConversationToProject(convoId, projectId);
      await reloadSidebar();
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "移动失败");
    }
  }

  function openCreateProjectDialog() {
    setEditingProject(null);
    setProjectNameDraft("");
    setProjectPathDraft("");
    setProjectDialogOpen(true);
  }

  function openEditProjectDialog(project: ProjectDTO) {
    setEditingProject(project);
    setProjectNameDraft(project.name);
    setProjectPathDraft(project.path ?? "");
    setProjectDialogOpen(true);
  }

  async function handleSaveProject() {
    if (!selectedAgentId || !projectNameDraft.trim()) return;
    const name = projectNameDraft.trim();
    const path = projectPathDraft.trim() || undefined;
    try {
      if (editingProject) {
        await updateProject(editingProject.id, { name, path });
      } else {
        await createProject(selectedAgentId, name, path);
      }
      setProjectDialogOpen(false);
      setProjectNameDraft("");
      setProjectPathDraft("");
      setEditingProject(null);
      loadGroups(selectedAgentId);
    } catch (e) {
      toast.error(e instanceof Error ? e.message : editingProject ? "保存项目失败" : "新建项目失败");
    }
  }

  async function confirmDeleteProject() {
    if (!deleteProjectTarget) return;
    const target = deleteProjectTarget;
    setDeleteProjectTarget(null);
    try {
      await deleteProject(target.id);
      if (selectedConvoId != null && (target.conversations ?? []).some((c) => c.id === selectedConvoId)) {
        setSelectedConvoId(null);
        setDraftProjectId(null);
        setBatches([]);
      }
      await reloadSidebar();
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "删除项目失败");
    }
  }

  function startNewConversation(projectId?: number) {
    if (!selectedAgentId) return;
    setDraftProjectId(projectId ?? null);
    selectedConvoIdRef.current = null;
    setSelectedConvoId(null);
    setBatches([]);
    setInput("");
    setPendingImages([]);
    setMobileConvoOpen(false);
  }

  async function handleSearchConversationSelect(conversationId: number) {
    try {
      const convo = await getConversation(conversationId);
      if (selectedAgentId == null || convo.agentId !== selectedAgentId) return;
      const alreadyLoaded = conversations.some((item) => item.id === conversationId)
        || pinnedConvs.some((item) => item.id === conversationId)
        || projects.some((project) => (project.conversations ?? []).some((item) => item.id === conversationId));
      if (!alreadyLoaded) {
        setConversations((prev) => [convo, ...prev.filter((item) => item.id !== conversationId)]);
      }
      setDraftProjectId(null);
      setSelectedConvoId(conversationId);
      setMobileConvoOpen(false);
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "打开会话失败");
    }
  }

  function handleNewConvoInProject(projectId: number) {
    startNewConversation(projectId);
  }

  function viewProjectFiles(project: ProjectDTO) {
    const agent = agents.find((item) => item.id === project.agentId);
    const relativePath = toWorkspaceRelativePath(agent?.workspaceFolder, project.path);
    const params = new URLSearchParams({ agentId: String(project.agentId) });
    if (relativePath) {
      params.set("path", relativePath);
    }
    navigate(`/workspace?${params.toString()}`);
  }

  const handleConvoScroll = useCallback((e: React.UIEvent<HTMLDivElement>) => {
    const el = e.currentTarget;
    const atBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 20;
    if (atBottom && hasMoreConvos && !loadingConvos && !loadingMoreConvos && selectedAgentId) {
      loadConversations(selectedAgentId, convoPage + 1, false);
    }
  }, [hasMoreConvos, loadingConvos, loadingMoreConvos, selectedAgentId, convoPage, loadConversations]);

  useEffect(() => {
    const el = convoListRef.current;
    if (!el) return;
    const maybeLoadMore = () => {
      if (collapsedGroups.other || loadingConvos || loadingMoreConvos || !hasMoreConvos || !selectedAgentId) return;
      if (el.scrollHeight <= el.clientHeight) {
        loadConversations(selectedAgentId, convoPage + 1, false);
      }
    };
    maybeLoadMore();
    const observer = new ResizeObserver(maybeLoadMore);
    observer.observe(el);
    return () => observer.disconnect();
  }, [conversations, collapsedGroups.other, hasMoreConvos, loadingConvos, loadingMoreConvos, selectedAgentId, convoPage, loadConversations]);

  const handleNewConvo = () => {
    startNewConversation();
  };

  const confirmDelete = async () => {
    if (deleteTargetId == null) return;
    const id = deleteTargetId;
    setDeleteTargetId(null);
    await deleteConversation(id);
    removeConversationEverywhere(id);
    if (selectedConvoId === id) {
      setSelectedConvoId(null);
      setDraftProjectId(null);
      setBatches([]);
    }
  };

  const startRename = (convo: ConversationDTO) => {
    setRenamingId(convo.id);
    setRenameDraft(convo.title ?? "");
  };

  const cancelRename = () => {
    setRenamingId(null);
    setRenameDraft("");
  };

  const commitRename = async () => {
    const id = renamingId;
    const title = renameDraft.trim();
    setRenamingId(null);
    setRenameDraft("");
    if (id == null || !title) return;
    try {
      const updated = await renameConversation(id, title);
      patchConversation(updated.id, updated);
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "重命名失败");
    }
  };

  const handleCopy = async (text: string, id: string) => {
    await navigator.clipboard.writeText(text);
    setCopiedId(id);
    setTimeout(() => setCopiedId(null), 2000);
  };

  const handleEdit = (batch: ChatEventBatchDTO) => {
    if (isCurrentConvoRunning) return;
    setEditingBatchId(batch.id);
    setEditDraft(batch.userContent);
  };

  const confirmEdit = async () => {
    if (!selectedConvoId || !editingBatchId || !editDraft.trim() || isCurrentConvoRunning) return;
    const content = editDraft.trim();
    const batchId = editingBatchId;
    setEditingBatchId(null);
    abortRef.current?.abort();
    await truncateAfterBatch(selectedConvoId, batchId, true);
    setBatches(await listBatches(selectedConvoId));
    void triggerChat(selectedConvoId, content);
  };

  const cancelEdit = () => {
    setEditingBatchId(null);
    setEditDraft("");
  };

  const handleRegenerate = async (batch: ChatEventBatchDTO) => {
    if (!selectedConvoId || isCurrentConvoRunning) return;
    const content = batch.userContent;
    abortRef.current?.abort();
    await truncateAfterBatch(selectedConvoId, batch.id, true);
    setBatches(await listBatches(selectedConvoId));
    void triggerChat(selectedConvoId, content);
  };

  const triggerChat = async (conversationId: number, content: string, images: string[] = []) => {
    if (streamConvoId === conversationId || runningConvoIds.has(conversationId)) return;
    const chatConvoId = conversationId;
    clearPendingStreamDeltas();
    followOutputRef.current = true;
    setShowJumpToLatest(false);
    streamConvoIdRef.current = chatConvoId;
    setStreamConvoId(chatConvoId);
    setPendingInterjections((previous) => ({ ...previous, [chatConvoId]: [] }));
    setOptimisticContent(content);
    setOptimisticImages(images);
    setStreamContent("");
    setStreamSteps([]);
    setStreamError(null);
    setPendingApprovals([]);
    setRunningConvoIds((prev) => new Set(prev).add(chatConvoId));

    try {
      const controller = new AbortController();
      abortRef.current = controller;
      const stream = await chatStream(chatConvoId, content, images, controller.signal, reasoningEffort ?? undefined);
      await consumeEventStream(chatConvoId, stream);
    } catch (e: unknown) {
      if (e instanceof DOMException && e.name === "AbortError") return;
      setStreamError(e instanceof Error ? e.message : "发送失败");
    }
    if (streamConvoIdRef.current !== chatConvoId) return;
    finishStream(chatConvoId);
  };

  const MAX_PENDING_IMAGES = 5;

  const handleImageSelect = async (files: FileList | File[] | null) => {
    if (!files || files.length === 0) return;
    const remaining = MAX_PENDING_IMAGES - pendingImages.length;
    if (remaining <= 0) {
      toast.error(`最多上传 ${MAX_PENDING_IMAGES} 张图片`);
      return;
    }
    const selected = Array.from(files).slice(0, remaining);
    if (files.length > remaining) {
      toast.error(`最多上传 ${MAX_PENDING_IMAGES} 张图片`);
    }
    for (const file of selected) {
      if (file.size > 10 * 1024 * 1024) {
        toast.error(`图片 ${file.name} 超过 10MB`);
        continue;
      }
      try {
        const dataUrl = await new Promise<string>((resolve, reject) => {
          const reader = new FileReader();
          reader.onload = () => resolve(reader.result as string);
          reader.onerror = () => reject(new Error("读取图片失败"));
          reader.readAsDataURL(file);
        });
        setPendingImages((prev) => [...prev, { dataUrl, name: file.name }]);
      } catch {
        toast.error(`读取图片 ${file.name} 失败`);
      }
    }
  };

  const handleSend = async () => {
    if ((!input.trim() && pendingImages.length === 0) || !selectedAgentId
      || (selectedConvoId == null && creatingConvoRef.current)) return;
    const content = input.trim();
    const convoId = selectedConvoId;
    if (isCurrentConvoRunning) {
      if (!content || convoId == null) return;
      if (pendingImages.length > 0) {
        toast.error("执行中仅支持文本插嘴，请先移除图片");
        return;
      }
      setInput("");
      try {
        await submitInterjection(convoId, content);
      } catch (e) {
        if (selectedConvoIdRef.current === convoId) {
          setInput((current) => current ? `${content}\n${current}` : content);
        }
        toast.error(e instanceof Error ? e.message : "插嘴发送失败");
      }
      return;
    }

    const imagesToSend = pendingImages;
    const images = imagesToSend.map((p) => p.dataUrl);
    setInput("");
    setPendingImages([]);
    if (convoId != null) {
      void triggerChat(convoId, content, images);
      return;
    }

    const agentId = selectedAgentId;
    const projectId = draftProjectId;
    creatingConvoRef.current = true;
    try {
      let convo = await createConversation(agentId, projectId ?? undefined);
      const policyId = currentPreferences.guardrailPolicyId;
      if (policyId != null && policies.some((p) => p.id === policyId) && convo.guardrailPolicyId !== policyId) {
        convo = await setConversationGuardrailPolicy(convo.id, policyId);
      }
      if (projectId == null) {
        setConversations((prev) => [convo, ...prev]);
        convoListRef.current?.scrollTo({ top: 0 });
      } else {
        loadGroups(agentId);
      }
      selectedConvoIdRef.current = convo.id;
      setSelectedConvoId(convo.id);
      setDraftProjectId(null);
      void triggerChat(convo.id, content, images);
    } catch (e) {
      if (selectedConvoIdRef.current == null) {
        setInput((current) => current ? `${content}\n${current}` : content);
        setPendingImages((current) => [...imagesToSend, ...current]);
      }
      toast.error(e instanceof Error ? e.message : "新建会话失败");
    } finally {
      creatingConvoRef.current = false;
    }
  };

  const handleCancelInterjection = async (interjectionId: string) => {
    if (selectedConvoId == null) return;
    const convoId = selectedConvoId;
    try {
      await cancelInterjection(convoId, interjectionId);
      removePendingInterjection(convoId, interjectionId);
      toast.success("已取消插嘴");
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "取消插嘴失败");
    }
  };

  const handleStop = async () => {
    if (selectedConvoId == null || stopping) return;
    setStopping(true);
    try {
      await stopChat(selectedConvoId);
      toast.success("已请求停止，将在当前步骤结束后终止");
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "停止失败");
    } finally {
      setStopping(false);
    }
  };

  function updateAgentPreference(patch: Partial<AgentPreferences>) {
    if (selectedAgentId == null) return;
    const next = writeAgentPreferences(selectedAgentId, patch);
    setAgentPreferencesMap((prev) => ({ ...prev, [selectedAgentId]: next }));
  }

  const handleReasoningEffortChange = (value: string) => {
    updateAgentPreference({ reasoningEffort: value });
  };

  const handlePolicyChange = async (value: string) => {
    const policyId = Number(value);
    if (selectedConvoId == null) {
      updateAgentPreference({ guardrailPolicyId: policyId });
      return;
    }
    try {
      const updated = await setConversationGuardrailPolicy(selectedConvoId, policyId);
      patchConversation(updated.id, updated);
      if (currentConvo?.type !== "SCHEDULED") {
        updateAgentPreference({ guardrailPolicyId: policyId });
      }
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "策略切换失败");
    }
  };

  useEffect(() => {
    const policyId = currentPreferences.guardrailPolicyId;
    if (selectedConvoId == null || currentConvo?.id !== selectedConvoId || currentConvo.type === "SCHEDULED") return;
    if (policyId == null || !policies.some((p) => p.id === policyId) || currentConvo.guardrailPolicyId === policyId) return;
    let cancelled = false;
    setConversationGuardrailPolicy(selectedConvoId, policyId)
      .then((updated) => {
        if (!cancelled) patchConversation(updated.id, updated);
      })
      .catch((e) => {
        if (!cancelled) toast.error(e instanceof Error ? e.message : "护栏偏好同步失败");
      });
    return () => { cancelled = true; };
  }, [selectedConvoId, currentConvo?.id, currentConvo?.type, currentConvo?.guardrailPolicyId,
    currentPreferences.guardrailPolicyId, policies]);

  const handleApprovalDecision = async (approve: boolean) => {
    const current = pendingApprovals[0];
    if (selectedConvoId == null || !current || decidingApproval) return;
    setDecidingApproval(true);
    try {
      await decideApproval(current.childConversationId ?? selectedConvoId, current.toolCallId, approve);
      setPendingApprovals((prev) => prev.filter((a) => a.toolCallId !== current.toolCallId));
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "操作失败");
    } finally {
      setDecidingApproval(false);
    }
  };

  const approvalDecisionRef = useRef(handleApprovalDecision);
  useEffect(() => {
    approvalDecisionRef.current = handleApprovalDecision;
  });

  useEffect(() => {
    if (pendingApprovals.length === 0) return;
    const handler = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      if (target && target.closest("input, textarea, select, button, [contenteditable='true'], [role='dialog']")) {
        return;
      }
      if (e.key === "y" || e.key === "Y" || e.key === "Enter") {
        e.preventDefault();
        approvalDecisionRef.current(true);
      } else if (e.key === "n" || e.key === "N" || e.key === "Escape") {
        e.preventDefault();
        approvalDecisionRef.current(false);
      }
    };
    window.addEventListener("keydown", handler);
    return () => window.removeEventListener("keydown", handler);
  }, [pendingApprovals.length]);

  const handleStreamEvent = (convoId: number, event: ChatEventDTO) => {
    switch (event.type) {
      case "interjection_queued":
        if (event.interjectionId && event.content) {
          addPendingInterjection(convoId, event.interjectionId, event.content);
        }
        break;
      case "interjection_cancelled":
        if (event.interjectionId) removePendingInterjection(convoId, event.interjectionId);
        break;
      case "user_message":
        flushStreamDeltas();
        if (event.interjectionId) removePendingInterjection(convoId, event.interjectionId);
        setStreamSteps((prev) => [...prev, { type: "user_message", content: event.content ?? "" }]);
        break;
      case "thinking":
        flushStreamDeltas();
        if (event.content) setStreamSteps((prev) => [...prev, { type: "thinking", content: event.content! }]);
        break;
      case "thinking_delta":
        pendingDeltasRef.current.push({ type: "thinking", content: event.content ?? "" });
        scheduleDeltaFlush();
        break;
      case "content_delta":
        pendingDeltasRef.current.push({ type: "content", content: event.content ?? "" });
        scheduleDeltaFlush();
        break;
      case "tool_call":
        flushStreamDeltas();
        setStreamSteps((prev) => [...prev, {
          type: "tool_call",
          toolCallId: event.toolCallId ?? undefined,
          name: event.toolName ?? "",
          args: event.toolArguments ?? "",
        }]);
        break;
      case "tool_result":
        setStreamSteps((prev) => {
          const updated = [...prev];
          const match = updated.find(
            (s) => s.type === "tool_call" && s.toolCallId === event.toolCallId && s.result === undefined
          );
          if (match) {
            match.result = event.content ?? "";
          }
          return updated;
        });
        break;
      case "content":
        flushStreamDeltas();
        setStreamContent(event.content ?? "");
        break;
      case "completed":
        flushStreamDeltas();
        break;
      case "error":
        setStreamError(event.content ?? "未知错误");
        break;
      case "context_status":
        if (event.contextPromptTokens != null) {
          setContextUsageMap((prev) => ({
            ...prev,
            [convoId]: {
              promptTokens: event.contextPromptTokens!,
              contextLength: event.contextLength ?? null,
            },
          }));
        }
        if (event.content === "NORMAL" || event.content === "LOW" || event.content === "VERY_LOW") {
          const status = event.content;
          setContextStatusMap((prev) => ({
            ...prev,
            [convoId]: status,
          }));
          setDismissedStatusMap((prev) => ({
            ...prev,
            [convoId]: false,
          }));
        }
        break;
      case "context_usage":
        if (event.contextPromptTokens != null) {
          setContextUsageMap((prev) => ({
            ...prev,
            [convoId]: {
              promptTokens: event.contextPromptTokens!,
              contextLength: event.contextLength ?? null,
            },
          }));
        }
        break;
      case "context_compression":
        break;
      case "stopped":
        break;
      case "approval": {
        const info = parseApprovalContent(event.content);
        if (!info || info.decision === "pending") {
          setPendingApprovals((prev) => {
            if (event.toolCallId == null || prev.some((a) => a.toolCallId === event.toolCallId)) return prev;
            return [...prev, {
              toolCallId: event.toolCallId,
              toolName: event.toolName ?? "",
              toolArguments: event.toolArguments ?? "",
              policyName: info?.policyName,
              childConversationId: info?.childConversationId ?? null,
            }];
          });
        } else {
          setPendingApprovals((prev) => prev.filter((a) => a.toolCallId !== event.toolCallId));
        }
        setStreamSteps((prev) => {
          const step: StreamStep = {
            type: "approval",
            toolCallId: event.toolCallId ?? undefined,
            name: event.toolName ?? "",
            args: event.toolArguments ?? "",
            approval: info,
          };
          const existingIdx = prev.findIndex((s) => s.type === "approval" && s.toolCallId === event.toolCallId);
          if (existingIdx >= 0) {
            const updated = [...prev];
            updated[existingIdx] = step;
            return updated;
          }
          return [...prev, step];
        });
        break;
      }
      case "subagent": {
        const info = parseSubagentContent(event.content);
        if (!info) break;
        setStreamSteps((prev) => {
          const idx = prev.findIndex((s) => s.type === "tool_call" && s.toolCallId === event.toolCallId);
          if (idx < 0) return prev;
          const updated = [...prev];
          updated[idx] = { ...updated[idx], subagent: info };
          return updated;
        });
        break;
      }
    }
  };

  const showHero = !loadingBatches && batches.length === 0 && !isCurrentConvoRunning && optimisticContent === null;
  const draftProject = selectedConvoId == null && draftProjectId != null
    ? projects.find((project) => project.id === draftProjectId) ?? null
    : null;
  const liveContextUsage = selectedConvoId != null ? contextUsageMap[selectedConvoId] : undefined;
  const contextPromptTokens = liveContextUsage?.promptTokens ?? currentConvo?.contextPromptTokens ?? 0;
  const usageContextLength = liveContextUsage?.contextLength ?? currentConvo?.contextLength ?? currentLlm?.contextLength ?? 0;

  const renderConvoItem = (convo: ConversationDTO, location: ConversationLocation) => {
    const busy = runningConvoIds.has(convo.id) || (!convo.title && generatingTitleId === convo.id);
    return (
      <ConversationItem
        key={`${location}-${convo.id}`}
        convo={convo}
        location={location}
        active={selectedConvoId === convo.id}
        busy={busy}
        renaming={renamingId === convo.id}
        renameDraft={renameDraft}
        projects={projects}
        onSelect={() => {
          setDraftProjectId(null);
          setSelectedConvoId(convo.id);
          setMobileConvoOpen(false);
        }}
        onRenameStart={() => startRename(convo)}
        onRenameChange={setRenameDraft}
        onRenameConfirm={commitRename}
        onRenameCancel={cancelRename}
        onTogglePin={() => togglePin(convo)}
        onMoveToProject={(pid) => moveConvoToProject(convo.id, pid)}
        onDelete={() => setDeleteTargetId(convo.id)}
      />
    );
  };

  const composer = (
    <>
      {selectedConvoId != null && (pendingInterjections[selectedConvoId]?.length ?? 0) > 0 && (
        <PendingInterjections
          items={pendingInterjections[selectedConvoId]}
          onCancel={handleCancelInterjection}
        />
      )}
      <ChatComposer
        pendingImages={pendingImages}
        input={input}
        canVision={canVision}
        isRunning={isCurrentConvoRunning}
        stopping={stopping}
        reasoningEffort={reasoningEffort}
        effortOptions={effortOptions}
        policies={policies}
        currentGuardrailPolicyId={currentGuardrailPolicyId}
        showContextUsage={!showHero && contextPromptTokens > 0 && usageContextLength > 0}
        contextPromptTokens={contextPromptTokens}
        contextLength={usageContextLength}
        textareaRef={composerTextareaRef}
        onInputChange={setInput}
        onRemoveImage={(index) => setPendingImages((previous) => previous.filter((_, i) => i !== index))}
        onFilesSelected={(files) => void handleImageSelect(files)}
        onSend={() => void handleSend()}
        onStop={() => void handleStop()}
        onReasoningEffortChange={handleReasoningEffortChange}
        onPolicyChange={(value) => void handlePolicyChange(value)}
      />
    </>
  );

  return (
    <div className="-m-3 flex h-[calc(100dvh-3.5rem)] sm:-m-4 lg:-m-6">
      {mobileConvoOpen && (
        <div className="fixed inset-0 z-40 bg-black/40 md:hidden" onClick={() => setMobileConvoOpen(false)} />
      )}
      {/* Left Panel */}
      <div className={`${mobileConvoOpen ? "fixed inset-y-0 left-0 z-50 flex shadow-xl" : "hidden"} w-72 max-w-[88vw] shrink-0 flex-col border-r bg-background md:relative md:flex md:bg-muted/30 md:shadow-none`}>
        <div className="flex items-center gap-2 border-b p-3">
          <div className="flex-1">
            <Select
              value={selectedAgentId != null ? String(selectedAgentId) : ""}
              onValueChange={(v) => handleAgentChange(Number(v))}
            >
            <SelectTrigger className="w-full" title="选择智能体（Shift+Tab 轮换）">
              <SelectValue placeholder="选择智能体" />
            </SelectTrigger>
            <SelectContent>
              {agents.map((a) => (
                <SelectItem key={a.id} value={String(a.id)}>{a.name}</SelectItem>
              ))}
            </SelectContent>
          </Select>
          </div>
          <Button variant="ghost" size="icon" className="md:hidden" onClick={() => setMobileConvoOpen(false)} title="关闭会话列表">
            <X className="size-4" />
          </Button>
        </div>

        <div className="flex items-center gap-2 border-b p-3">
          <Button className="min-w-0 flex-1" size="sm" onClick={handleNewConvo} disabled={!selectedAgentId}>
            <SquarePen className="mr-1 size-4" />
            新对话
          </Button>
          <ConversationSearchDialog
            key={selectedAgentId ?? "none"}
            agentId={selectedAgentId}
            onSelect={(conversationId) => void handleSearchConversationSelect(conversationId)}
          />
        </div>

        <div className="flex-1 overflow-y-auto" ref={convoListRef} onScroll={handleConvoScroll}>
          {pinnedConvs.length > 0 && (
            <div>
              <ConversationGroupHeader
                label="已钉选"
                collapsed={!!collapsedGroups.pinned}
                onToggle={() => toggleGroup("pinned")}
              />
              {!collapsedGroups.pinned && pinnedConvs.map((c) => renderConvoItem(c, "pinned"))}
            </div>
          )}

          {projects.length > 0 && (
            <div>
              <ConversationGroupHeader
                label="项目"
                collapsed={!!collapsedGroups.projects}
                onToggle={() => toggleGroup("projects")}
                actions={
                  <Button variant="ghost" size="icon-xs" title="新建项目" onClick={openCreateProjectDialog}>
                    <Plus className="size-3.5" />
                  </Button>
                }
              />
              {!collapsedGroups.projects && projects.map((project) => {
                const projectCollapsed = !!collapsedGroups[`project-${project.id}`];
                return (
                  <div key={project.id}>
                    <ProjectRow
                      project={project}
                      collapsed={projectCollapsed}
                      onToggle={() => toggleGroup(`project-${project.id}`)}
                      onNewConversation={() => handleNewConvoInProject(project.id)}
                      onViewFiles={() => viewProjectFiles(project)}
                      onEdit={() => openEditProjectDialog(project)}
                      onDelete={() => setDeleteProjectTarget(project)}
                    />
                    {!projectCollapsed && (project.conversations ?? []).map((c) => renderConvoItem(c, "project"))}
                  </div>
                );
              })}
            </div>
          )}

          <ConversationGroupHeader
            label="会话"
            collapsed={!!collapsedGroups.other}
            onToggle={() => toggleGroup("other")}
            actions={
              <>
                <Button variant="ghost" size="icon-xs" title="新建会话" onClick={handleNewConvo} disabled={!selectedAgentId}>
                  <SquarePen className="size-3.5" />
                </Button>
                <DropdownMenu>
                  <DropdownMenuTrigger asChild>
                    <Button variant="ghost" size="icon-xs">
                      <MoreHorizontal className="size-3.5" />
                    </Button>
                  </DropdownMenuTrigger>
                  <DropdownMenuContent align="start">
                    <DropdownMenuItem onClick={openCreateProjectDialog}>
                      <FolderPlus className="size-3.5" />
                      新建项目
                    </DropdownMenuItem>
                  </DropdownMenuContent>
                </DropdownMenu>
              </>
            }
          />
          {!collapsedGroups.other && conversations.map((c) => renderConvoItem(c, "other"))}
          {loadingMoreConvos && <div className="py-2 text-center text-xs text-muted-foreground">加载中...</div>}
          {loadingConvos && conversations.length === 0 && <div className="py-2 text-center text-xs text-muted-foreground">加载中...</div>}
        </div>
      </div>

      {/* Right Panel - Chat Area */}
      <div className="flex min-w-0 flex-1 flex-col">
        <div className="flex h-11 items-center gap-2 border-b bg-muted/30 px-2 md:hidden">
          <Button variant="ghost" size="icon" onClick={() => setMobileConvoOpen(true)} title="会话列表">
            <MessagesSquare className="size-4" />
          </Button>
          <span className="min-w-0 flex-1 truncate text-sm">{currentConvo?.title ?? (selectedAgentId ? "新对话" : "选择智能体")}</span>
          <Button variant="ghost" size="icon" onClick={handleNewConvo} disabled={!selectedAgentId} title="新对话">
            <SquarePen className="size-4" />
          </Button>
        </div>
        {selectedAgentId ? (
          showHero ? (
            <div className="flex flex-1 flex-col items-center justify-center gap-10 p-4">
              <div className="flex max-w-full items-center gap-3">
                {draftProject ? (
                  <>
                    <Folder className="size-9 shrink-0 text-muted-foreground" strokeWidth={1.5} />
                    <span className="min-w-0 truncate text-2xl font-medium tracking-tight" title={draftProject.name}>
                      {draftProject.name}
                    </span>
                  </>
                ) : (
                  <>
                    <img src="/favicon.svg" alt="喵爪" className="size-10 rounded-full border bg-white p-1 shadow-sm" />
                    <span className="text-2xl font-medium tracking-tight">接下来有什么计划？</span>
                  </>
                )}
              </div>
              <div className="w-full max-w-3xl">{composer}</div>
            </div>
          ) : (
          <>
            <div className="relative flex-1 min-h-0">
              <div ref={messagesContainerRef} onScroll={handleMessagesScroll} className="h-full overflow-y-auto p-2 sm:p-4">
              {loadingBatches ? (
                <div className="flex h-full items-center justify-center text-muted-foreground">加载中...</div>
              ) : (
                <div className="mx-auto max-w-3xl space-y-4">
                  {(() => {
                    const status = selectedConvoId ? contextStatusMap[selectedConvoId] : undefined;
                    const showAlert = status && status !== "NORMAL" && selectedConvoId && !dismissedStatusMap[selectedConvoId];
                    return (
                      <AnimatePresence>
                        {showAlert && (
                          <motion.div
                            key={`context-alert-${selectedConvoId}`}
                            initial={{ opacity: 0, y: -12 }}
                            animate={{ opacity: 1, y: 0 }}
                            exit={{ opacity: 0, y: -12 }}
                            className="sticky top-0 z-10 mb-2"
                          >
                            <Alert
                              variant={status === "VERY_LOW" ? "destructive" : "default"}
                              className={status === "LOW" ? "border-amber-500/50 text-amber-700 dark:text-amber-400 [&>svg]:text-amber-500" : undefined}
                            >
                              <TriangleAlert className="size-4" />
                              <AlertTitle>{status === "VERY_LOW" ? "上下文空间严重不足" : "上下文空间不足"}</AlertTitle>
                              <AlertDescription>注意：当上下文空间使用超过93%时，系统将自动进行上下文压缩。</AlertDescription>
                              <AlertAction>
                                <Button
                                  variant="ghost"
                                  size="icon"
                                  className="h-6 w-6"
                                  onClick={() => setDismissedStatusMap((prev) => ({ ...prev, [selectedConvoId!]: true }))}
                                >
                                  <X className="size-4" />
                                </Button>
                              </AlertAction>
                            </Alert>
                          </motion.div>
                        )}
                      </AnimatePresence>
                    );
                  })()}
                  {batches.filter((batch) => !(streamConvoId === selectedConvoId && batch.status === "RUNNING")).map((batch) => {
                    if (batch.type === "CONTEXT_COMPACTION") {
                      const notice = batch.events.find((event) => event.type === "context_compression")?.content;
                      return (
                        <div key={batch.id} className="flex justify-center">
                          <div className="rounded-full bg-muted px-4 py-1.5 text-xs text-muted-foreground">
                            {notice ?? "系统已进行主动上下文压缩"}
                          </div>
                        </div>
                      );
                    }
                    const contentEvents = batch.events.filter((event) => event.type === "content");
                    const answerEvent = contentEvents[contentEvents.length - 1];
                    return (
                    <div key={batch.id} className="space-y-2">
                      {batch.type === "SUBAGENT_RESULT" ? (
                        <div className="flex justify-center py-1">
                          <div className="max-w-full whitespace-pre-wrap rounded-lg border bg-muted/50 px-4 py-2 text-center text-xs text-muted-foreground">
                            {batch.userContent}
                          </div>
                        </div>
                      ) : (
                      <div className="flex flex-col items-end">
                        <div className={`flex items-start justify-end gap-2 ${editingBatchId === batch.id ? "w-full" : ""}`}>
                          <div className={`flex ${editingBatchId === batch.id ? "w-full sm:w-[80%]" : "max-w-[95%] sm:max-w-[80%]"} flex-col`}>
                            {editingBatchId === batch.id ? (
                              <div className="rounded-lg bg-primary px-4 py-2 text-sm text-primary-foreground">
                                <textarea
                                  ref={editTextareaRef}
                                  value={editDraft}
                                  onChange={(e) => setEditDraft(e.target.value)}
                                  className="w-full resize-none bg-transparent text-sm outline-none"
                                  rows={1}
                                  autoFocus
                                  onKeyDown={(e) => {
                                    if (e.key === "Enter" && !e.shiftKey) { e.preventDefault(); confirmEdit(); }
                                    if (e.key === "Escape") cancelEdit();
                                  }}
                                />
                                <div className="mt-2 flex justify-end gap-1 border-t border-primary-foreground/20 pt-2">
                                  <Button variant="ghost" size="sm" className="h-6 text-xs text-primary-foreground hover:bg-primary-foreground/20" onClick={cancelEdit}>取消</Button>
                                  <Button size="sm" className="h-6 bg-primary-foreground text-xs text-primary hover:bg-primary-foreground/90" onClick={confirmEdit}>发送</Button>
                                </div>
                              </div>
                            ) : (
                              <div className="rounded-lg bg-primary px-4 py-2 text-sm text-primary-foreground">
                                {batch.attachments && batch.attachments.length > 0 && (
                                  <div className="mb-2 flex flex-wrap gap-2">
                                    {batch.attachments.map((att) => (
                                      <button
                                        key={att.name}
                                        type="button"
                                        className="cursor-zoom-in"
                                        aria-label={`预览图片 ${att.name}`}
                                        onClick={() => setPreviewImage({ url: att.url, name: att.name })}
                                      >
                                        <img src={att.url} alt={att.name} className="max-h-40 rounded" />
                                      </button>
                                    ))}
                                  </div>
                                )}
                                <div className="whitespace-pre-wrap">{batch.userContent}</div>
                              </div>
                            )}
                            {editingBatchId !== batch.id && (
                              <div className="flex items-center gap-1 pt-1">
                                <Tooltip>
                                  <TooltipTrigger asChild>
                                    <Button variant="ghost" size="icon-xs" onClick={() => handleCopy(batch.userContent, `user-${batch.id}`)}>
                                      {copiedId === `user-${batch.id}` ? <Check className="size-3 text-green-500" /> : <Copy className="size-3" />}
                                    </Button>
                                  </TooltipTrigger>
                                  <TooltipContent>复制</TooltipContent>
                                </Tooltip>
                                <Tooltip>
                                  <TooltipTrigger asChild>
                                    <Button variant="ghost" size="icon-xs" onClick={() => handleEdit(batch)}>
                                      <Pencil className="size-3" />
                                    </Button>
                                  </TooltipTrigger>
                                  <TooltipContent>编辑</TooltipContent>
                                </Tooltip>
                              </div>
                            )}
                          </div>
                          <Avatar className="mt-0.5 size-7 shrink-0">
                            <AvatarImage src={user?.avatarUrl ?? undefined} />
                            <AvatarFallback className="text-xs">{user?.displayName?.[0]?.toUpperCase() ?? "U"}</AvatarFallback>
                          </Avatar>
                        </div>
                      </div>
                      )}
                      {/* Agent response bubble */}
                      {batch.events.length > 0 && (
                        <div className="w-full min-w-0">
                          <div className="mb-2 flex items-center gap-2">
                            <Avatar className="size-7 shrink-0">
                              <AvatarImage src={currentAgent?.avatarUrl ?? undefined} />
                              <AvatarFallback className="text-xs">{currentAgent?.name?.[0]?.toUpperCase() ?? "A"}</AvatarFallback>
                            </Avatar>
                            <span className="truncate text-sm font-medium">{currentAgent?.name ?? "AI"}</span>
                            <span className="shrink-0 text-xs text-muted-foreground">
                              {new Date(batch.createdAt).toLocaleTimeString("zh-CN", { hour: "2-digit", minute: "2-digit" })}
                            </span>
                          </div>
                          <BatchBubble events={batch.events} onOpenSubagent={openSubagent} />
                          <div className="mt-1 flex flex-wrap items-center gap-1">
                            <Tooltip>
                              <TooltipTrigger asChild>
                                <Button variant="ghost" size="icon-xs" onClick={() => answerEvent?.content && handleCopy(answerEvent.content, `agent-${batch.id}`)}>
                                  {copiedId === `agent-${batch.id}` ? <Check className="size-3 text-green-500" /> : <Copy className="size-3" />}
                                </Button>
                              </TooltipTrigger>
                              <TooltipContent>复制</TooltipContent>
                            </Tooltip>
                            <Tooltip>
                              <TooltipTrigger asChild>
                                <Button variant="ghost" size="icon-xs" onClick={() => handleRegenerate(batch)} disabled={isCurrentConvoRunning}>
                                  <RefreshCw className="size-3" />
                                </Button>
                              </TooltipTrigger>
                              <TooltipContent>重新生成</TooltipContent>
                            </Tooltip>
                            {batch.inputTokens != null && batch.outputTokens != null && (
                              <span className="ml-2 flex items-center gap-2 text-xs text-muted-foreground">
                                <Tooltip>
                                  <TooltipTrigger asChild>
                                    <span className="inline-flex items-center gap-0.5"><ArrowUp className="size-3" />{batch.inputTokens}</span>
                                  </TooltipTrigger>
                                  <TooltipContent>输入 tokens</TooltipContent>
                                </Tooltip>
                                <Tooltip>
                                  <TooltipTrigger asChild>
                                    <span className="inline-flex items-center gap-0.5"><ArrowDown className="size-3" />{batch.outputTokens}</span>
                                  </TooltipTrigger>
                                  <TooltipContent>输出 tokens</TooltipContent>
                                </Tooltip>
                              </span>
                            )}
                            {batch.cachedTokens != null && batch.cachedTokens > 0 && (
                              <Tooltip>
                                <TooltipTrigger asChild>
                                  <span className="ml-2 inline-flex items-center gap-0.5 text-xs text-muted-foreground">
                                    <Database className="size-3" />
                                    {batch.cachedTokens}
                                  </span>
                                </TooltipTrigger>
                                <TooltipContent>缓存输入 tokens</TooltipContent>
                              </Tooltip>
                            )}
                            {batch.outputTokensPerSecond != null && (
                              <Tooltip>
                                <TooltipTrigger asChild>
                                  <span className="ml-2 inline-flex items-center gap-0.5 text-xs text-muted-foreground">
                                    <Zap className="size-3" />
                                    {batch.outputTokensPerSecond.toFixed(1)} tok/s
                                  </span>
                                </TooltipTrigger>
                                <TooltipContent>平均输出速度</TooltipContent>
                              </Tooltip>
                            )}
                            {batch.completedAt && (() => {
                              const d = new Date(batch.completedAt);
                              const pad = (n: number) => String(n).padStart(2, "0");
                              return (
                              <span className="inline-flex items-center gap-0.5 text-xs text-muted-foreground">
                                <Clock className="size-3 ml-2" />
                                {((batch.completedAt - batch.createdAt) / 1000).toFixed(1)}s
                                <span className="ml-1">{d.getFullYear()}-{pad(d.getMonth() + 1)}-{pad(d.getDate())} {pad(d.getHours())}:{pad(d.getMinutes())}:{pad(d.getSeconds())}</span>
                              </span>
                              );
                            })()}
                          </div>
                        </div>
                      )}
                      {batch.status === "ERROR" && batch.errorMessage && (
                        <div className="flex items-start justify-start gap-2">
                          <Avatar className="mt-0.5 size-7 shrink-0">
                            <AvatarImage src={currentAgent?.avatarUrl ?? undefined} />
                            <AvatarFallback className="text-xs">{currentAgent?.name?.[0]?.toUpperCase() ?? "A"}</AvatarFallback>
                          </Avatar>
                          <div className="text-destructive text-sm">{batch.errorMessage}</div>
                        </div>
                      )}
                    </div>
                  );
                  })}

                  {/* Optimistic user bubble during streaming */}
                  {(optimisticContent !== null || optimisticImages.length > 0) && streamConvoId === selectedConvoId && (
                    <div className="flex items-start justify-end gap-2">
                      <div className="max-w-[95%] rounded-lg bg-primary px-3 py-2 text-sm text-primary-foreground sm:max-w-[80%] sm:px-4">
                        {optimisticImages.length > 0 && (
                          <div className="mb-2 flex flex-wrap gap-2">
                            {optimisticImages.map((dataUrl, i) => (
                              <img key={i} src={dataUrl} alt="" className="max-h-40 rounded" />
                            ))}
                          </div>
                        )}
                        {optimisticContent && <div className="whitespace-pre-wrap">{optimisticContent}</div>}
                      </div>
                      <Avatar className="mt-0.5 size-7 shrink-0">
                        <AvatarImage src={user?.avatarUrl ?? undefined} />
                        <AvatarFallback className="text-xs">{user?.displayName?.[0]?.toUpperCase() ?? "U"}</AvatarFallback>
                      </Avatar>
                    </div>
                  )}

                  {/* Streaming agent response */}
                  {streamConvoId === selectedConvoId && (
                    <div className="w-full min-w-0">
                      <div className="mb-2 flex items-center gap-2">
                        <Avatar className="size-7 shrink-0">
                          <AvatarImage src={currentAgent?.avatarUrl ?? undefined} />
                          <AvatarFallback className="text-xs">{currentAgent?.name?.[0]?.toUpperCase() ?? "A"}</AvatarFallback>
                        </Avatar>
                        <span className="truncate text-sm font-medium">{currentAgent?.name ?? "AI"}</span>
                        <span className="shrink-0 text-xs text-muted-foreground">正在生成</span>
                      </div>
                      <StreamBubble steps={streamSteps} thinking={!streamContent && !streamError && streamSteps.length === 0} onOpenSubagent={openSubagent} />
                      {streamError && <div className="mt-2 text-destructive">{streamError}</div>}
                    </div>
                  )}

                  <div ref={messagesEndRef} />
                </div>
              )}
              </div>
              {showJumpToLatest && (
                <Button
                  size="sm"
                  variant="secondary"
                  className="absolute bottom-4 left-1/2 z-20 -translate-x-1/2 rounded-full shadow-md"
                  onClick={jumpToLatest}
                >
                  <ArrowDown className="size-3.5" />
                  回到最新
                </Button>
              )}
            </div>

            <div className="p-2 sm:p-4">
              <div className="mx-auto max-w-3xl">
                {pendingApprovals.length > 0 && (() => {
                  const current = pendingApprovals[0];
                  return (
                  <div
                    className="mb-2 rounded-xl border border-amber-500/50 bg-background p-3 shadow-sm"
                  >
                    <div className="flex items-center gap-2 text-sm">
                      <ShieldAlert className="size-4 text-amber-500" />
                      <span className="font-medium">{current.childConversationId != null ? "子任务审批" : "审批请求"}</span>
                      {current.policyName && (
                        <span className="text-xs text-muted-foreground">{current.policyName}</span>
                      )}
                      {pendingApprovals.length > 1 && (
                        <span className="ml-auto rounded bg-muted px-1.5 py-0.5 text-xs text-muted-foreground">
                          1/{pendingApprovals.length}
                        </span>
                      )}
                    </div>
                    <div className="mt-2 flex items-center gap-2 text-xs">
                      <span className="rounded bg-muted px-1.5 py-0.5 font-medium">{current.toolName}</span>
                      <code className="flex-1 truncate text-muted-foreground" title={approvalArgsPreview(current.toolArguments)}>
                        {approvalArgsPreview(current.toolArguments)}
                      </code>
                    </div>
                    <div className="mt-3 flex flex-wrap items-center gap-2">
                      <Button size="sm" className="h-7" onClick={() => handleApprovalDecision(true)} disabled={decidingApproval}>
                        <Check className="size-3.5" />
                        批准
                        <kbd className="ml-1 hidden rounded border bg-primary-foreground/20 px-1 text-[10px] sm:inline">Y</kbd>
                      </Button>
                      <Button size="sm" variant="outline" className="h-7" onClick={() => handleApprovalDecision(false)} disabled={decidingApproval}>
                        <X className="size-3.5" />
                        拒绝
                        <kbd className="ml-1 hidden rounded border bg-muted px-1 text-[10px] sm:inline">N</kbd>
                      </Button>
                      <Button size="sm" variant="ghost" className="ml-auto h-7 text-muted-foreground" onClick={handleStop}>
                        <Square className="size-3" fill="currentColor" />
                        中断执行
                      </Button>
                    </div>
                  </div>
                  );
                })()}
                {composer}
              </div>
            </div>
          </>
          )
        ) : (
          <div className="flex flex-1 items-center justify-center text-muted-foreground">
            请先选择一个智能体
          </div>
        )}
      </div>

      <AlertDialog open={deleteTargetId != null} onOpenChange={(open) => { if (!open) setDeleteTargetId(null); }}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>删除会话</AlertDialogTitle>
            <AlertDialogDescription>确定要删除该会话吗？删除后无法恢复。</AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>取消</AlertDialogCancel>
            <AlertDialogAction onClick={confirmDelete}>删除</AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>

      <Dialog open={projectDialogOpen} onOpenChange={setProjectDialogOpen}>
        <DialogContent className="max-w-sm">
          <DialogHeader>
            <DialogTitle>{editingProject ? "编辑项目" : "新建项目"}</DialogTitle>
          </DialogHeader>
          <Input
            autoFocus
            value={projectNameDraft}
            onChange={(e) => setProjectNameDraft(e.target.value)}
            onKeyDown={(e) => { if (e.key === "Enter") handleSaveProject(); }}
            placeholder="项目名称"
          />
          <Input
            value={projectPathDraft}
            onChange={(e) => setProjectPathDraft(e.target.value)}
            onKeyDown={(e) => { if (e.key === "Enter") handleSaveProject(); }}
            placeholder={editingProject ? "项目路径" : "留空自动使用 projects/<项目ID>"}
          />
          <DialogFooter>
            <Button variant="outline" onClick={() => setProjectDialogOpen(false)}>取消</Button>
            <Button onClick={handleSaveProject} disabled={!projectNameDraft.trim()}>{editingProject ? "保存" : "创建"}</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <AlertDialog open={deleteProjectTarget != null} onOpenChange={(open) => { if (!open) setDeleteProjectTarget(null); }}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>删除项目</AlertDialogTitle>
            <AlertDialogDescription>
              确定要删除项目「{deleteProjectTarget?.name}」吗？其中的 {(deleteProjectTarget?.conversations ?? []).length} 个会话将被一并删除，无法恢复。
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>取消</AlertDialogCancel>
            <AlertDialogAction onClick={confirmDeleteProject}>删除</AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>

      <ImagePreviewDialog image={previewImage} onClose={() => setPreviewImage(null)} />

      {subagentView && (
        <SubagentDrawer
          key={subagentView.id}
          childConversationId={subagentView.id}
          description={subagentView.description}
          open={subagentView != null}
          onClose={() => setSubagentView(null)}
        />
      )}
    </div>
  );
}
