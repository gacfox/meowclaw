import type {
  ApiResult,
  MemoryConsolidationConfig,
  MemoryConsolidationStatus,
  UpdateMemoryConsolidationConfig,
} from "@/types";
import { request } from "./request";

export async function getMemoryConsolidationConfig(): Promise<MemoryConsolidationConfig> {
  const res = await request<MemoryConsolidationConfig>("/api/memory-consolidation/config");
  return res.data;
}

export async function updateMemoryConsolidationConfig(
  data: UpdateMemoryConsolidationConfig,
): Promise<MemoryConsolidationConfig> {
  const res = await request<MemoryConsolidationConfig>("/api/memory-consolidation/config", {
    method: "PUT",
    body: JSON.stringify(data),
  });
  return res.data;
}

export async function triggerMemoryConsolidation(): Promise<ApiResult<MemoryConsolidationStatus>> {
  return request<MemoryConsolidationStatus>("/api/memory-consolidation/trigger", {
    method: "POST",
  });
}

export async function getMemoryConsolidationStatus(): Promise<MemoryConsolidationStatus> {
  const res = await request<MemoryConsolidationStatus>("/api/memory-consolidation/status");
  return res.data;
}
