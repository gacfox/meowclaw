package com.gacfox.meowclaw.service.a2a;

import com.gacfox.meowclaw.dto.a2a.A2AAgentEndpointDTO;
import com.gacfox.meowclaw.dto.a2a.A2AApiKeyDTO;
import com.gacfox.meowclaw.dto.a2a.A2AConfigDTO;
import com.gacfox.meowclaw.dto.a2a.UpdateA2AConfigRequest;
import com.gacfox.meowclaw.repository.AgentRepository;
import com.gacfox.meowclaw.service.system.SystemConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

@Service
public class A2AConfigService {
    static final String ENABLED_KEY = "a2a.enabled";
    static final String PUBLIC_BASE_URL_KEY = "a2a.public-base-url";
    static final String API_KEY_HASH_KEY = "a2a.api-key-hash";
    static final String API_KEY_PREFIX_KEY = "a2a.api-key-prefix";
    static final String API_KEY_CREATED_AT_KEY = "a2a.api-key-created-at";
    static final String DEFAULT_PUBLIC_BASE_URL = "http://127.0.0.1:8080";

    private final SystemConfigService systemConfigService;
    private final AgentRepository agentRepository;
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    public A2AConfigService(SystemConfigService systemConfigService, AgentRepository agentRepository) {
        this.systemConfigService = systemConfigService;
        this.agentRepository = agentRepository;
    }

    @Transactional(readOnly = true)
    public A2AConfigDTO getConfig() {
        String publicBaseUrl = getPublicBaseUrl();
        List<A2AAgentEndpointDTO> agents = agentRepository.findAll(Sort.by("id")).stream()
                .map(agent -> new A2AAgentEndpointDTO(
                        agent.getId(),
                        agent.getName(),
                        agentCardUrl(publicBaseUrl, agent.getId()),
                        jsonRpcUrl(publicBaseUrl, agent.getId())))
                .toList();
        return new A2AConfigDTO(
                isEnabled(),
                publicBaseUrl,
                isApiKeyConfigured(),
                systemConfigService.get(API_KEY_PREFIX_KEY, ""),
                parseLong(systemConfigService.get(API_KEY_CREATED_AT_KEY, null)),
                agents);
    }

    @Transactional
    public A2AConfigDTO updateConfig(UpdateA2AConfigRequest request) {
        if (request.getEnabled() == null) {
            throw new IllegalArgumentException("enabled 不能为空");
        }
        String publicBaseUrl = normalizePublicBaseUrl(request.getPublicBaseUrl());
        if (request.getEnabled() && !isApiKeyConfigured()) {
            throw new IllegalStateException("请先生成 A2A API Key，再开启服务");
        }
        systemConfigService.set(PUBLIC_BASE_URL_KEY, publicBaseUrl);
        systemConfigService.set(ENABLED_KEY, Boolean.toString(request.getEnabled()));
        return getConfig();
    }

    @Transactional
    public synchronized A2AApiKeyDTO generateApiKey() {
        byte[] random = new byte[32];
        secureRandom.nextBytes(random);
        String apiKey = "mca2a_" + Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        long createdAt = System.currentTimeMillis();
        String prefix = apiKey.substring(0, 16);
        systemConfigService.set(API_KEY_HASH_KEY, sha256(apiKey));
        systemConfigService.set(API_KEY_PREFIX_KEY, prefix);
        systemConfigService.set(API_KEY_CREATED_AT_KEY, Long.toString(createdAt));
        return new A2AApiKeyDTO(apiKey, prefix, createdAt);
    }

    @Transactional
    public synchronized A2AConfigDTO revokeApiKey() {
        systemConfigService.set(ENABLED_KEY, Boolean.FALSE.toString());
        systemConfigService.set(API_KEY_HASH_KEY, "");
        systemConfigService.set(API_KEY_PREFIX_KEY, "");
        systemConfigService.set(API_KEY_CREATED_AT_KEY, "");
        return getConfig();
    }

    @Transactional(readOnly = true)
    public boolean isEnabled() {
        return Boolean.parseBoolean(systemConfigService.get(ENABLED_KEY, Boolean.FALSE.toString()));
    }

    @Transactional(readOnly = true)
    public boolean isApiKeyConfigured() {
        return !systemConfigService.get(API_KEY_HASH_KEY, "").isBlank();
    }

    @Transactional(readOnly = true)
    public boolean matchesApiKey(String candidate) {
        String expectedHex = systemConfigService.get(API_KEY_HASH_KEY, "");
        if (candidate == null || candidate.isBlank() || expectedHex.isBlank()) {
            return false;
        }
        try {
            byte[] expected = HexFormat.of().parseHex(expectedHex);
            byte[] actual = MessageDigest.getInstance("SHA-256")
                    .digest(candidate.getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception e) {
            return false;
        }
    }

    @Transactional(readOnly = true)
    public String getPublicBaseUrl() {
        return normalizePublicBaseUrl(systemConfigService.get(PUBLIC_BASE_URL_KEY, DEFAULT_PUBLIC_BASE_URL));
    }

    public String agentCardUrl(Long agentId) {
        return agentCardUrl(getPublicBaseUrl(), agentId);
    }

    public String jsonRpcUrl(Long agentId) {
        return jsonRpcUrl(getPublicBaseUrl(), agentId);
    }

    private String agentCardUrl(String publicBaseUrl, Long agentId) {
        return publicBaseUrl + "/.well-known/" + agentId + "/agent-card.json";
    }

    private String jsonRpcUrl(String publicBaseUrl, Long agentId) {
        return publicBaseUrl + "/a2a/agents/" + agentId;
    }

    static String normalizePublicBaseUrl(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("外部访问地址不能为空");
        }
        try {
            URI uri = URI.create(value.trim()).normalize();
            String scheme = uri.getScheme();
            if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getQuery() != null || uri.getFragment() != null) {
                throw new IllegalArgumentException("外部访问地址必须是合法的 HTTP(S) 地址");
            }
            String result = uri.toString();
            while (result.endsWith("/")) {
                result = result.substring(0, result.length() - 1);
            }
            return result;
        } catch (IllegalArgumentException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("外部访问地址")) {
                throw e;
            }
            throw new IllegalArgumentException("外部访问地址必须是合法的 HTTP(S) 地址", e);
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("无法生成 API Key 摘要", e);
        }
    }

    private Long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
