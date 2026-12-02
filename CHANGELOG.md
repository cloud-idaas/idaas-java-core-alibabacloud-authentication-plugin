## 0.0.3-beta

- Apply the captured Core connect and read timeouts to the EIAM OpenAPI client. Tea handles the signed request using its own transport.

- Require Core 0.0.9-beta and use its request identity snapshot for EIAM token issuance.
- Include the authentication plugin version in the official EIAM HTTP User-Agent.
- EIAM OpenAPI HTTP 5xx responses now raise a Core server exception. Callers that caught `com.aliyun.tea.TeaException` for server failures should catch `com.cloud_idaas.core.exception.ServerException` and use `getStatusCode()`, `getErrorCode()` and `getRequestId()` for retry decisions and diagnostics.

0.0.2-beta:
-Add OpenAPI endpoint conversion logic
-Refine exception handling logic
0.0.1-beta:
-Implements the PluginCredentialProvider interface from idaas-java-core-sdk
