package com.cloud_idaas.provider.plugin;

import com.aliyun.teaopenapi.models.Config;
import com.cloud_idaas.core.config.*;
import com.cloud_idaas.core.credential.IDaaSTokenResponse;
import com.cloud_idaas.core.exception.ConfigException;
import com.cloud_idaas.core.exception.ClientException;
import com.cloud_idaas.core.exception.ServerException;
import com.cloud_idaas.core.exception.HttpException;
import com.cloud_idaas.core.domain.constants.ErrorCode;
import com.google.gson.JsonObject;
import java.util.Properties;
import com.cloud_idaas.core.provider.PluginCredentialRequest;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class AlibabaCloudPluginWireTest {
    private static String version(String resource, String property) throws Exception {
        Properties metadata = new Properties();
        try (InputStream in = AlibabaCloudPluginWireTest.class.getResourceAsStream(resource)) {
            assertNotNull(in);
            metadata.load(in);
        }
        String value = metadata.getProperty(property);
        assertNotNull(value);
        assertTrue(value.matches("[A-Za-z0-9._+-]+"));
        return value;
    }

    private AlibabaCloudPluginCredentialProvider offlinePlugin() {
        return new AlibabaCloudPluginCredentialProvider() {
            @Override Config openApiConfig(String endpoint) {
                return new Config().setEndpoint(endpoint).setUserAgent("PluginCaller/2").setProtocol("http").setAccessKeyId("offline-key").setAccessKeySecret("offline-secret");
            }
        };
    }

    @Test
    void signedRequestUsesCapturedIdentityAndExactlyOneComposedUserAgent() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<List<String>> headers = new AtomicReference<>();
        AtomicReference<String> sent = new AtomicReference<>();
        server.createContext("/", exchange -> {
            headers.set(exchange.getRequestHeaders().get("User-Agent"));
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream body = exchange.getRequestBody()) {
                int b;
                while ((b = body.read()) != -1) bytes.write(b);
            }
            sent.set(exchange.getRequestURI() + " " + new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            byte[] response = "{\"TokenResponse\":{\"AccessToken\":\"opaque\",\"ExpiresIn\":60,\"TokenType\":\"Bearer\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            IDaaSClientConfig source = new IDaaSClientConfig();
            source.setOpenApiEndpoint("https://127.0.0.1:" + server.getAddress().getPort());
            source.setIdaasInstanceId(" instance-original ");
            source.setClientId(" app-original ");
            HttpConfiguration settings = new HttpConfiguration();
            settings.setUserAgentHostnameEnabled(false);
            settings.setUserAgentApplicationName("original");
            settings.setConnectTimeout(3200);
            settings.setReadTimeout(7300);
            source.setHttpConfiguration(settings);
            PluginCredentialRequest request = UserAgentContext.withComponents(Arrays.asList("caller/1", "caller/1"),
                    () -> new PluginCredentialRequest("aud|read", source));
            source.setClientId("app-changed");
            settings.setUserAgentApplicationName("changed");
            Config teaConfig = offlinePlugin().openApiConfig("127.0.0.1:" + server.getAddress().getPort());
            AlibabaCloudPluginCredentialProvider provider = new AlibabaCloudPluginCredentialProvider() {
                @Override Config openApiConfig(String host) { return teaConfig; }
            };
            IDaaSTokenResponse result = provider.getCredentialForRequest(request);
            assertEquals(3200, teaConfig.getConnectTimeout().intValue());
            assertEquals(7300, teaConfig.getReadTimeout().intValue());
            assertFalse(sent.get().contains("%20"));
            assertEquals("opaque", result.getAccessToken());
            assertEquals("Bearer", result.getTokenType());
            assertEquals(1, headers.get().size());
            String ua = headers.get().get(0);
            String generated = com.aliyun.teautil.Common.getUserAgent(null);
            String expectedPrefix = generated.chars().allMatch(c -> c >= 32 && c <= 126) ? generated + " " : "";
            assertTrue(ua.startsWith(expectedPrefix + "PluginCaller/2 idaas-java-core-sdk/"));
            assertTrue(ua.contains("idaas-java-core-sdk/" + version("/com/cloud_idaas/core/sdk-version.properties", "core.version")));
            assertEquals(ua.indexOf("caller/1"), ua.lastIndexOf("caller/1"));
            assertTrue(ua.contains("caller/1"));
            assertTrue(ua.contains("idaas-java-core-alibabacloud-authentication-plugin/" + version("/com/cloud_idaas/provider/plugin/version.properties", "version")));
            assertTrue(ua.contains("app/original"));
            assertFalse(ua.contains("hostname/"));
            assertTrue(sent.get().contains("app-original"));
            assertTrue(sent.get().contains("instance-original"));
            assertFalse(sent.get().contains("app-changed"));
            teaConfig.setUserAgent(null);
            provider.getCredentialForRequest(request);
            assertTrue(headers.get().get(0).startsWith(expectedPrefix + "idaas-java-core-sdk/"));
            settings.setUserAgentOverride("CustomApp/9");
            source.setHttpConfiguration(settings);
            provider.getCredentialForRequest(new PluginCredentialRequest("aud|read", source));
            assertEquals(Arrays.asList("CustomApp/9"), headers.get());
            settings.setUserAgentOverride("bad\r\nheader");
            assertEquals("InvalidUserAgent", assertThrows(ConfigException.class,
                    () -> new PluginCredentialRequest("aud|read", source)).getErrorCode());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void requiresItsOpenApiEndpointBeforeAttemptingAuthentication() {
        PluginCredentialRequest request = new PluginCredentialRequest("aud|read", new IDaaSClientConfig());
        assertEquals(ErrorCode.OPEN_API_ENDPOINT_NOT_FOUND.getCode(),
                assertThrows(ConfigException.class, () -> offlinePlugin().getCredentialForRequest(request)).getErrorCode());
        for (String scope : Arrays.asList(null, "", " \t ")) {
            assertEquals(ErrorCode.INVALID_SCOPE.getCode(), assertThrows(ConfigException.class,
                    () -> offlinePlugin().getCredentialForRequest(new PluginCredentialRequest(scope, new IDaaSClientConfig()))).getErrorCode());
        }
    }
    @Test
    void validatesNormalizedEndpointAndIdentityBeforeClientInitialization() {
        IDaaSClientConfig config = new IDaaSClientConfig();
        AlibabaCloudPluginCredentialProvider plugin = new AlibabaCloudPluginCredentialProvider() {
            @Override Config openApiConfig(String host) {
                throw new IllegalStateException(new java.io.IOException("private-marker"));
            }
        };
        for (String endpoint : Arrays.asList("https://", " http:// ")) {
            config.setOpenApiEndpoint(endpoint);
            assertEquals(ErrorCode.OPEN_API_ENDPOINT_NOT_FOUND.getCode(), assertThrows(ConfigException.class,
                    () -> plugin.getCredentialForRequest(new PluginCredentialRequest("aud|read", config))).getErrorCode());
        }
        config.setOpenApiEndpoint("https://eiam.example.com");
        assertEquals(ErrorCode.IDAAS_INSTANCE_ID_NOT_FOUND.getCode(), assertThrows(ConfigException.class,
                () -> plugin.getCredentialForRequest(new PluginCredentialRequest("aud|read", config))).getErrorCode());
        config.setIdaasInstanceId("instance");
        config.setClientId(" ");
        assertEquals(ErrorCode.CLIENT_ID_NOT_FOUND.getCode(), assertThrows(ConfigException.class,
                () -> plugin.getCredentialForRequest(new PluginCredentialRequest("aud|read", config))).getErrorCode());
        config.setClientId("app");
        ConfigException error = assertThrows(ConfigException.class,
                () -> plugin.getCredentialForRequest(new PluginCredentialRequest("aud|read", config)));
        assertEquals("OpenApiClientInitializationFailed", error.getErrorCode());
        assertFalse(error.getMessage().contains("private-marker"));
        assertNull(error.getCause());
    }

    @Test
    void invalidCallerMetadataIsRejectedBeforeTeaAndConnectionFailuresAreRedacted() throws Exception {
        HttpServer unused = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String endpoint = "127.0.0.1:" + unused.getAddress().getPort();
        unused.start();
        unused.stop(0);
        IDaaSClientConfig source = new IDaaSClientConfig();
        source.setOpenApiEndpoint(endpoint);
        source.setClientId("private-marker");
        source.setIdaasInstanceId("instance");
        HttpConfiguration settings = new HttpConfiguration();
        settings.setUserAgentApplicationName("bad\r\nmetadata");
        source.setHttpConfiguration(settings);
        assertEquals("InvalidUserAgent", assertThrows(ConfigException.class,
                () -> offlinePlugin().getCredentialForRequest(new PluginCredentialRequest("aud|read", source))).getErrorCode());
        settings.setUserAgentApplicationName("good");
        HttpException network = assertThrows(HttpException.class,
                () -> offlinePlugin().getCredentialForRequest(new PluginCredentialRequest("aud|read", source)));
        assertNull(network.getCause());
        assertFalse(network.getMessage().contains("private-marker"));
        assertFalse(network.getMessage().contains(endpoint));
    }

    @Test
    void knownHttpStatusSurvivesInvalidServiceIdentifiers() throws Exception {
        AtomicReference<JsonObject> response = new AtomicReference<>(new JsonObject());
        java.util.concurrent.atomic.AtomicInteger status = new java.util.concurrent.atomic.AtomicInteger(403);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] bytes = response.get().toString().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status.get(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            IDaaSClientConfig source = new IDaaSClientConfig();
            source.setOpenApiEndpoint("127.0.0.1:" + server.getAddress().getPort());
            source.setClientId("app");
            source.setIdaasInstanceId("instance");
            PluginCredentialRequest request = new PluginCredentialRequest("aud|read", source);
            AlibabaCloudPluginCredentialProvider plugin = offlinePlugin();
            for (String invalid : Arrays.asList(null, "", "null", " ", "unsafe\ncode", new String(new char[257]).replace('\0', 'x'))) {
                JsonObject body = new JsonObject();
                if (invalid != null) body.addProperty("Code", invalid);
                body.addProperty("Message", "private-marker");
                body.addProperty("RequestId", "unsafe\r\nid");
                response.set(body);
                ClientException error = assertThrows(ClientException.class, () -> plugin.getCredentialForRequest(request));
                assertEquals(403, error.getStatusCode());
                assertEquals("403", error.getErrorCode());
                assertNull(error.getRequestId());
                assertFalse(error.getMessage().contains("private-marker"));
                assertNull(error.getCause());
            }
            JsonObject wrongType = new JsonObject();
            wrongType.addProperty("Code", true);
            wrongType.addProperty("RequestId", 123);
            response.set(wrongType);
            ClientException malformed = assertThrows(ClientException.class, () -> plugin.getCredentialForRequest(request));
            assertEquals("403", malformed.getErrorCode());
            assertNull(malformed.getRequestId());
            status.set(200);
            response.set(new JsonObject());
            assertEquals("InvalidTokenResponse", assertThrows(com.cloud_idaas.core.exception.CredentialException.class,
                    () -> plugin.getCredentialForRequest(request)).getErrorCode());
            status.set(503);
            JsonObject body = new JsonObject();
            body.addProperty("Code", "Temporary.Unavailable");
            body.addProperty("RequestId", "req-1");
            response.set(body);
            ServerException error = assertThrows(ServerException.class, () -> plugin.getCredentialForRequest(request));
            assertEquals(503, error.getStatusCode());
            assertEquals("Temporary.Unavailable", error.getErrorCode());
            assertEquals("req-1", error.getRequestId());
        } finally {
            server.stop(0);
        }
    }
}
