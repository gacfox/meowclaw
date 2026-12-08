export interface A2AAgentEndpoint {
  agentId: number;
  agentName: string;
  agentCardUrl: string;
  jsonRpcUrl: string;
}

export interface A2AConfig {
  enabled: boolean;
  publicBaseUrl: string;
  apiKeyConfigured: boolean;
  apiKeyPrefix: string;
  apiKeyCreatedAt: number | null;
  agents: A2AAgentEndpoint[];
}

export interface A2AApiKey {
  apiKey: string;
  prefix: string;
  createdAt: number;
}
