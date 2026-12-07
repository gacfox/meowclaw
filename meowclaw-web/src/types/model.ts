export type RetryStrategy = "NONE" | "FIXED" | "EXPONENTIAL";

export interface RetryPolicyDTO {
  strategy: RetryStrategy;
  maxRetries: number;
  fixedDelaySeconds: string | null;
  maxBackoffSeconds: string | null;
}

export interface RetryPolicyRequest {
  strategy: RetryStrategy;
  maxRetries?: number;
  fixedDelaySeconds?: string;
  maxBackoffSeconds?: string;
}

export interface LlmDTO {
  id: number;
  name: string;
  endpointUrl: string;
  sk: string | null;
  model: string;
  maxTokens: number | null;
  contextLength: number | null;
  temperature: number | null;
  capabilities: string | null;
  reasoningEffortOptions: string | null;
  retryPolicy: RetryPolicyDTO;
  createdAt: number;
  updatedAt: number;
}

export interface LlmTestResultDTO {
  success: boolean;
  content: string | null;
  durationMs: number | null;
  errorMessage: string | null;
}

export interface EmbeddingModelDTO {
  id: number;
  name: string;
  endpointUrl: string;
  sk: string | null;
  model: string;
  dimensions: number;
  createdAt: number;
  updatedAt: number;
}

export interface EmbeddingModelTestResultDTO {
  success: boolean;
  dimensions: number | null;
  errorMessage: string | null;
}

export interface ToolInfoDTO {
  name: string;
  description: string;
}
