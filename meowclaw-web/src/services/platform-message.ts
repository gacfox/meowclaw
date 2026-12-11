import type {
  PageResult,
  PlatformMessageDTO,
  PlatformMessageListItemDTO,
  PlatformMessageReadStatus,
} from "@/types";
import { request } from "./request";

export const PLATFORM_MESSAGE_CHANGED_EVENT = "meowclaw:platform-message-changed";

export interface PlatformMessageQuery {
  readStatus: PlatformMessageReadStatus;
  agentId?: number;
  keyword?: string;
  startTime?: number;
  endTime?: number;
  page: number;
  size: number;
}

export function notifyPlatformMessageChanged() {
  window.dispatchEvent(new CustomEvent(PLATFORM_MESSAGE_CHANGED_EVENT));
}

export async function listPlatformMessages(query: PlatformMessageQuery): Promise<PageResult<PlatformMessageListItemDTO>> {
  const params = new URLSearchParams({
    readStatus: query.readStatus,
    page: String(query.page - 1),
    size: String(query.size),
  });
  if (query.agentId !== undefined) params.set("agentId", String(query.agentId));
  if (query.keyword?.trim()) params.set("keyword", query.keyword.trim());
  if (query.startTime !== undefined) params.set("startTime", String(query.startTime));
  if (query.endTime !== undefined) params.set("endTime", String(query.endTime));
  const res = await request<PageResult<PlatformMessageListItemDTO>>(`/api/platform-message?${params}`);
  return { ...res.data, current: query.page, pageSize: query.size };
}

export async function getPlatformMessageUnreadCount(): Promise<number> {
  const res = await request<number>("/api/platform-message/unread-count");
  return res.data;
}

export async function getPlatformMessage(id: number): Promise<PlatformMessageDTO> {
  const res = await request<PlatformMessageDTO>(`/api/platform-message/${id}`);
  return res.data;
}

export async function markPlatformMessagesRead(ids: number[]) {
  await request<void>("/api/platform-message/read", {
    method: "PUT",
    body: JSON.stringify({ ids }),
  });
}

export async function markPlatformMessageUnread(id: number) {
  await request<void>(`/api/platform-message/${id}/unread`, { method: "PUT" });
}

export async function deletePlatformMessages(ids: number[]) {
  await request<void>("/api/platform-message", {
    method: "DELETE",
    body: JSON.stringify({ ids }),
  });
}
