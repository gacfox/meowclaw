import type { ConversationDTO, ChatEventBatchDTO, PageResult, ConversationHistoryDTO, SidebarGroupsDTO } from "@/types";
import { getToken } from "./request";
import { request } from "./request";

export async function listConversations(agentId: number, page: number, size: number, type?: string, ungrouped?: boolean): Promise<PageResult<ConversationDTO>> {
  const params = new URLSearchParams({ agentId: String(agentId), page: String(page), size: String(size) });
  if (type) params.set("type", type);
  if (ungrouped) params.set("ungrouped", "true");
  const res = await request<PageResult<ConversationDTO>>(`/api/conversation?${params}`);
  return res.data;
}

export async function listSidebarGroups(agentId: number): Promise<SidebarGroupsDTO> {
  const res = await request<SidebarGroupsDTO>(`/api/conversation/sidebar-groups?agentId=${agentId}`);
  return res.data;
}

export async function createConversation(agentId: number, projectId?: number): Promise<ConversationDTO> {
  const res = await request<ConversationDTO>("/api/conversation", {
    method: "POST",
    body: JSON.stringify(projectId != null ? { agentId, projectId } : { agentId }),
  });
  return res.data;
}

export async function pinConversation(id: number, pinned: boolean): Promise<ConversationDTO> {
  const res = await request<ConversationDTO>(`/api/conversation/${id}/pin`, {
    method: "PUT",
    body: JSON.stringify({ pinned }),
  });
  return res.data;
}

export async function moveConversationToProject(id: number, projectId: number | null): Promise<ConversationDTO> {
  const res = await request<ConversationDTO>(`/api/conversation/${id}/project`, {
    method: "PUT",
    body: JSON.stringify({ projectId }),
  });
  return res.data;
}

export async function getConversation(id: number): Promise<ConversationDTO> {
  const res = await request<ConversationDTO>(`/api/conversation/${id}`);
  return res.data;
}

export async function deleteConversation(id: number) {
  return request(`/api/conversation/${id}`, { method: "DELETE" });
}

export async function renameConversation(id: number, title: string): Promise<ConversationDTO> {
  const res = await request<ConversationDTO>(`/api/conversation/${id}/title`, {
    method: "PUT",
    body: JSON.stringify({ title }),
  });
  return res.data;
}

export async function listBatches(conversationId: number): Promise<ChatEventBatchDTO[]> {
  const res = await request<ChatEventBatchDTO[]>(`/api/conversation/${conversationId}/batch`);
  return res.data;
}

export async function chatStream(conversationId: number, content: string, images?: string[], signal?: AbortSignal, reasoningEffort?: string): Promise<ReadableStream<Uint8Array>> {
  const token = getToken();
  const headers: Record<string, string> = { "Content-Type": "application/json" };
  if (token) {
    headers["Authorization"] = `Bearer ${token}`;
  }
  const res = await fetch(`/api/conversation/${conversationId}/chat`, {
    method: "POST",
    headers,
    body: JSON.stringify({ content, images: images && images.length > 0 ? images : undefined, reasoningEffort }),
    signal,
  });
  return res.body!;
}

export async function submitInterjection(conversationId: number, content: string): Promise<void> {
  await request<{ interjectionId: string }>(`/api/conversation/${conversationId}/interjections`, {
    method: "POST",
    body: JSON.stringify({ content }),
  });
}

export async function cancelInterjection(conversationId: number, interjectionId: string) {
  return request(`/api/conversation/${conversationId}/interjections/${interjectionId}`, { method: "DELETE" });
}

export async function watchStream(conversationId: number, signal?: AbortSignal): Promise<ReadableStream<Uint8Array>> {
  const token = getToken();
  const headers: Record<string, string> = {};
  if (token) {
    headers["Authorization"] = `Bearer ${token}`;
  }
  const res = await fetch(`/api/conversation/${conversationId}/watch`, { headers, signal });
  return res.body!;
}

export async function listRunningConversations(): Promise<number[]> {
  const res = await request<number[]>("/api/conversation/running-ids");
  return res.data;
}

export async function stopChat(conversationId: number) {
  return request(`/api/conversation/${conversationId}/stop`, { method: "POST" });
}

export async function truncateAfterBatch(conversationId: number, batchId: number, includeSelf = false) {
  return request(`/api/conversation/${conversationId}/batch/${batchId}/truncate?includeSelf=${includeSelf}`, {
    method: "DELETE",
  });
}

export async function waitForTitle(id: number, timeoutMs = 35_000): Promise<string | null> {
  const token = getToken();
  const headers: Record<string, string> = {};
  if (token) headers["Authorization"] = `Bearer ${token}`;
  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    const res = await fetch(`/api/conversation/${id}/title-wait`, { headers, signal: controller.signal });
    clearTimeout(timer);
    if (!res.ok) return null;
    const json = await res.json();
    return json.data?.title || null;
  } catch {
    return null;
  }
}

export interface HistorySessionsQuery {
  type?: string;
  agentId?: number;
  keyword?: string;
  startTime?: number;
  endTime?: number;
  page: number;
  size: number;
}

export async function listHistorySessions(query: HistorySessionsQuery): Promise<PageResult<ConversationHistoryDTO>> {
  const params = new URLSearchParams();
  params.set("page", String(query.page));
  params.set("size", String(query.size));
  if (query.type) params.set("type", query.type);
  if (query.agentId !== undefined) params.set("agentId", String(query.agentId));
  if (query.keyword) params.set("keyword", query.keyword);
  if (query.startTime !== undefined) params.set("startTime", String(query.startTime));
  if (query.endTime !== undefined) params.set("endTime", String(query.endTime));
  const res = await request<PageResult<ConversationHistoryDTO>>(`/api/conversation/history?${params}`);
  return res.data;
}

export async function batchDeleteConversations(ids: number[]) {
  return request("/api/conversation/batch", {
    method: "DELETE",
    body: JSON.stringify(ids),
  });
}

export async function deleteAllConversations() {
  return request("/api/conversation/all", { method: "DELETE" });
}
