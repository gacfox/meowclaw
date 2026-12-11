export type PlatformMessageReadStatus = "ALL" | "UNREAD" | "READ";

export interface PlatformMessageListItemDTO {
  id: number;
  agentId: number;
  agentName: string;
  title: string;
  contentPreview: string;
  read: boolean;
  readAt: number | null;
  createdAt: number;
}

export interface PlatformMessageDTO {
  id: number;
  agentId: number;
  agentName: string;
  title: string;
  content: string;
  read: boolean;
  readAt: number | null;
  createdAt: number;
}
