import type { A2AApiKey, A2AConfig } from "@/types";
import { request } from "./request";

export async function getA2AConfig(): Promise<A2AConfig> {
  const res = await request<A2AConfig>("/api/a2a/config");
  return res.data;
}

export async function updateA2AConfig(data: {
  enabled: boolean;
  publicBaseUrl: string;
}): Promise<A2AConfig> {
  const res = await request<A2AConfig>("/api/a2a/config", {
    method: "PUT",
    body: JSON.stringify(data),
  });
  return res.data;
}

export async function generateA2AApiKey(): Promise<A2AApiKey> {
  const res = await request<A2AApiKey>("/api/a2a/api-key", {
    method: "POST",
  });
  return res.data;
}

export async function revokeA2AApiKey(): Promise<A2AConfig> {
  const res = await request<A2AConfig>("/api/a2a/api-key", {
    method: "DELETE",
  });
  return res.data;
}
