export interface MemoryEntityDTO {
  id: number;
  name: string;
}

export interface MemoryRelationDTO {
  id: number;
  entityId: number;
  description: string;
}

export interface MemoryNodeDTO {
  id: number;
  type: string;
  content: string;
  lastAccessedAt: number | null;
  createdAt: number;
  updatedAt: number;
  entities: MemoryEntityDTO[] | null;
  relations: MemoryRelationDTO[] | null;
}

export interface MemoryEntityWithCount {
  id: number;
  name: string;
  memoryCount: number;
}

export interface MemoryGraph {
  memories: { id: number; type: string; content: string }[];
  entities: { id: number; name: string }[];
  relations: { memoryId: number; entityId: number; description: string }[];
}

export type MemoryConsolidationTriggerType = "CRON" | "FIXED_INTERVAL";

export interface MemoryConsolidationConfig {
  enabled: boolean;
  triggerType: MemoryConsolidationTriggerType;
  cronExpression: string;
  intervalMinutes: number;
}

export interface UpdateMemoryConsolidationConfig {
  enabled: boolean;
  triggerType: MemoryConsolidationTriggerType;
  cronExpression: string;
  intervalMinutes: number;
}

export type MemoryConsolidationRunState = "IDLE" | "RUNNING" | "COMPLETED" | "FAILED";

export interface MemoryConsolidationStatus {
  state: MemoryConsolidationRunState;
  runId: number | null;
  startedAt: number | null;
  finishedAt: number | null;
  currentAgentId: number | null;
  currentAgentName: string | null;
  totalAgents: number;
  processedAgents: number;
  sampledCount: number;
  processedCount: number;
  mergedCount: number;
  orphanEntityCount: number;
  llmFailureCount: number;
  staleSkipCount: number;
  indexFailureCount: number;
  failedCount: number;
  error: string | null;
}
