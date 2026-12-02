package com.cloud_idaas.provider.plugin;

import com.aliyun.eiam20211201.Client;
import com.aliyun.eiam20211201.models.GenerateOauthTokenRequest;
import com.aliyun.eiam20211201.models.GenerateOauthTokenResponse;
import com.aliyun.eiam20211201.models.GenerateOauthTokenResponseBody;
import com.aliyun.tea.TeaException;
import com.aliyun.teaopenapi.models.Config;
import com.cloud_idaas.core.config.HttpConfiguration;
import com.cloud_idaas.core.config.UserAgentConfig;
import com.cloud_idaas.core.config.UserAgentContext;
import com.cloud_idaas.core.provider.PluginCredentialRequest;
import com.cloud_idaas.core.credential.IDaaSTokenResponse;
import com.cloud_idaas.core.domain.constants.ErrorCode;
import com.cloud_idaas.core.exception.*;
import com.cloud_idaas.core.factory.IDaaSCredentialProviderFactory;
import com.cloud_idaas.core.provider.PluginCredentialProvider;
import com.cloud_idaas.core.util.ScopeUtil;

import java.io.IOException;
import java.time.Instant;
import java.util.*;

public class AlibabaCloudPluginCredentialProvider implements PluginCredentialProvider {

    private static final String COMPONENT = UserAgentConfig.component(AlibabaCloudPluginCredentialProvider.class,
            "/com/cloud_idaas/provider/plugin/version.properties", "idaas-java-core-alibabacloud-authentication-plugin");

    @Override
    public String getName() {
        return "alibabacloudPluginCredentialProvider";
    }

    @Override
    public IDaaSTokenResponse getIDaaSCredential(String scope) {
        IDaaSCredentialProviderFactory.RequestContext identity = IDaaSCredentialProviderFactory.captureRequestContext();
        return issue(scope, identity.getOpenApiEndpoint(), identity.getIdaasInstanceId(), identity.getClientId(),
                identity.getHttpConfiguration(), UserAgentContext.currentComponents());
    }

    @Override
    public IDaaSTokenResponse getCredentialForRequest(PluginCredentialRequest request) {
        return issue(request.getScope(), request.getOpenApiEndpoint(), request.getIdaasInstanceId(), request.getClientId(),
                request.getHttpConfiguration(), request.getUserAgentComponents());
    }

    Config openApiConfig(String endpoint) {
        return new Config().setEndpoint(endpoint).setCredential(new com.aliyun.credentials.Client());
    }

    private IDaaSTokenResponse issue(String scope, String endpoint, String instance, String appId,
                                     HttpConfiguration settings, List<String> callers) {
        AudienceScope audienceScope = convertScope(scope);
        String host = getOpenApiEndpoint(endpoint);
        if (host.isEmpty()) {
            throw new ConfigException(ErrorCode.OPEN_API_ENDPOINT_NOT_FOUND.getCode(),
                    "OpenAPI endpoint is required by the Alibaba Cloud authentication plugin");
        }
        if (instance == null || instance.trim().isEmpty()) {
            throw new ConfigException(ErrorCode.IDAAS_INSTANCE_ID_NOT_FOUND.getCode(), "IDaaS instance ID is required");
        }
        if (appId == null || appId.trim().isEmpty()) {
            throw new ConfigException(ErrorCode.CLIENT_ID_NOT_FOUND.getCode(), "Application client ID is required");
        }
        List<String> components = new ArrayList<>(callers);
        components.add(COMPONENT);
        Config openApi;
        try {
            openApi = openApiConfig(host);
            openApi.setConnectTimeout(settings.getConnectTimeout()).setReadTimeout(settings.getReadTimeout());
        } catch (RuntimeException e) {
            throw initializationFailure();
        }
        // Compose before calling Tea so invalid caller metadata keeps its configuration error.
        String official = UserAgentConfig.officialUserAgent(com.aliyun.teautil.Common.getUserAgent(null), openApi.getUserAgent());
        String userAgent = UserAgentConfig.compose(settings, official, components);
        Client client;
        try {
            client = new Client(openApi) {
                @Override
                public String getUserAgent() {
                    return userAgent;
                }
            };
        } catch (Exception e) {
            throw initializationFailure();
        }
        GenerateOauthTokenRequest request = new GenerateOauthTokenRequest()
                .setInstanceId(instance.trim())
                .setApplicationId(appId.trim())
                .setAudience(audienceScope.getAudience())
                .setScopeValues(audienceScope.getScopeValues());
        Instant started = Instant.now();
        GenerateOauthTokenResponse response;
        try {
            response = client.generateOauthToken(request);
        } catch (TeaException e) {
            throw handleTeaException(e);
        } catch (Exception e) {
            throw requestFailure(e);
        }
        if (response == null || response.getBody() == null || response.getBody().getTokenResponse() == null) {
            throw new CredentialException("InvalidTokenResponse", "EIAM OpenAPI returned no token");
        }
        return IDaaSTokenResponse.validatePluginAccessToken(convertIDaaSTokenResponse(response.getBody().getTokenResponse()), started);
    }

    private static ConfigException initializationFailure() {
        return new ConfigException("OpenApiClientInitializationFailed", "Unable to initialize EIAM OpenAPI client");
    }

    private String getOpenApiEndpoint(String openApiEndpoint) {
        String realEndpoint = openApiEndpoint == null ? "" : openApiEndpoint.trim();

        if (realEndpoint.startsWith("https://")) {
            realEndpoint = realEndpoint.substring(8);
        } else if (realEndpoint.startsWith("http://")) {
            realEndpoint = realEndpoint.substring(7);
        }

        return realEndpoint;
    }

    private AudienceScope convertScope(String scopes){
        List<String> scopeList = ScopeUtil.splitScope(scopes);
        Set<String> audiences = new HashSet<>();
        Set<String> scopeValues = new HashSet<>();
        for (String scope : scopeList) {
            if (!ScopeUtil.isValidScope(scope)){
                throw new ConfigException(ErrorCode.INVALID_SCOPE.getCode(), String.format("Invalid scope: %s", scope));
            }
            String[] scopeSplit = scope.split("\\|");
            audiences.add(scopeSplit[0]);
            scopeValues.add(scopeSplit[1]);
        }
        if (audiences.isEmpty()) throw new ConfigException(ErrorCode.INVALID_SCOPE.getCode(), "An application scope is required");
        if (audiences.size() > 1){
            throw new ConfigException(ErrorCode.MULTIPLE_AUDIENCE_NOT_SUPPORTED.getCode(), "Multiple Audience is not supported");
        }
        AudienceScope audienceScope = new AudienceScope();
        audienceScope.setAudience(audiences.iterator().next());
        audienceScope.setScopeValues(new ArrayList<>(scopeValues));
        return audienceScope;
    }

    private IDaaSTokenResponse convertIDaaSTokenResponse(GenerateOauthTokenResponseBody.GenerateOauthTokenResponseBodyTokenResponse tokenResponse) {
        IDaaSTokenResponse idaasTokenResponse = new IDaaSTokenResponse();
        idaasTokenResponse.setAccessToken(tokenResponse.getAccessToken());
        idaasTokenResponse.setTokenType(tokenResponse.getTokenType() == null ? "Bearer" : tokenResponse.getTokenType());
        if (tokenResponse.getExpiresIn() != null) idaasTokenResponse.setExpiresIn(tokenResponse.getExpiresIn());
        if (tokenResponse.getExpiresAt() != null) idaasTokenResponse.setExpiresAt(tokenResponse.getExpiresAt());
        return idaasTokenResponse;
    }

    private RuntimeException handleTeaException(TeaException e) {
        Integer status = e.getStatusCode();
        String message = "EIAM OpenAPI credential request failed";
        if (status == null || status < 400) return requestFailure(e);
        Map<String, Object> data = e.getData();
        String requestId = null;
        if (data != null) {
            for (String name : Arrays.asList("RequestId", "requestId", "request_id")) {
                requestId = safeIdentifier(data.get(name));
                if (requestId != null) break;
            }
        }
        // The generated client stringifies the code, including non-string JSON values.
        Object receivedCode = e.getCode();
        if (data != null && data.containsKey("Code")) receivedCode = data.get("Code");
        else if (data != null && data.containsKey("code")) receivedCode = data.get("code");
        String code = safeIdentifier(receivedCode);
        if (code == null) code = status.toString();
        if (status >= 500) return new ServerException(status, code, message, requestId);
        return new ClientException(status, code, message, requestId);
    }

    private static String safeIdentifier(Object raw) {
        if (!(raw instanceof String)) return null;
        String value = (String) raw;
        return !"null".equalsIgnoreCase(value) && value.matches("[A-Za-z0-9._:-]{1,256}") ? value : null;
    }

    private static RuntimeException requestFailure(Exception failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof IOException) return new HttpException("EIAM OpenAPI transport failed");
        }
        return new IDaaSUnexpectedException("Unable to obtain a credential from EIAM OpenAPI");
    }
}
