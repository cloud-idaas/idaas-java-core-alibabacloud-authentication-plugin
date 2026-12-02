# idaas-java-core-alibabacloud-authentication-plugin

[![Java Version](https://img.shields.io/badge/java-8%2B-blue)](https://www.java.com/)
[![License](https://img.shields.io/badge/license-Apache%202.0-green.svg)](LICENSE)
[![Development Status](https://img.shields.io/badge/status-Beta-orange)](https://github.com/cloud-idaas/idaas-java-core-alibabacloud-authentication-plugin)

IDaaS（身份即服务）核心 SDK 的认证插件，提供阿里云 EIAM 集成，用于机器间（M2M）认证。

[English](README.md)

## 功能特性

- **阿里云 EIAM 集成**：无缝集成阿里云 EIAM 服务，实现 OAuth2 令牌生成
- **插件化架构**：实现了 `idaas-java-core-sdk` 中的 `PluginCredentialProvider` 接口
- **自动注册**：通过 SPI（服务提供者接口）机制自动注册为插件

## 环境要求

- Java >= 8

## 依赖项

- `idaas-java-core-sdk` >= 0.0.9-beta

## 安装

### Maven

在 `pom.xml` 中添加以下依赖：

```xml
<dependency>
    <groupId>com.cloud-idaas</groupId>
    <artifactId>idaas-java-core-alibabacloud-authentication-plugin</artifactId>
    <version>0.0.3-beta</version>
</dependency>
```
[SDK 最新版本](https://mvnrepository.com/artifact/com.cloud-idaas/idaas-java-core-alibabacloud-authentication-plugin)

## 快速开始

### 1. 配置文件

创建配置文件 `~/.cloud_idaas/client_config.json`：

```json
{
    "idaasInstanceId": "your-idaas-instance-id",
    "clientId": "your-client-id",
    "issuer": "your-idaas-issuer-url",
    "tokenEndpoint": "your-idaas-token-endpoint",
    "scope": "your-requested-scope",
    "openApiEndpoint": "your-open-api-endpoint",
    "authnConfiguration": {
        "authenticationSubject": "CLIENT",
        "authnMethod": "PLUGIN",
        "pluginName": "alibabacloudPluginCredentialProvider"
    }
}
```

### 2. 代码使用示例

```java
import com.cloud_idaas.core.factory.IDaaSCredentialProviderFactory;
import com.cloud_idaas.core.credential.IDaaSCredentialProvider;
import com.cloud_idaas.core.credential.IDaaSTokenResponse;

public class sample {

    public static void main(String[] args) {

        // 初始化（自动加载配置文件）
        IDaaSCredentialProviderFactory.init();

        // 获取凭证提供器
        IDaaSCredentialProvider credentialProvider = IDaaSCredentialProviderFactory.getIDaaSCredentialProvider();
        
        // 获取访问令牌
        System.out.println(credentialProvider.getBearerToken());
    }
}
```

## 配置详情

### 完整配置示例

```json
{
    "idaasInstanceId": "idaas_xxx",
    "clientId": "app_xxx",
    "issuer": "https://xxx/api/v2/iauths_system/oauth2",
    "tokenEndpoint": "https://xxx/api/v2/iauths_system/oauth2/token",
    "scope": "api.example.com|read:file",
    "openApiEndpoint": "eiam.[region_id].aliyuncs.com",
    "authnConfiguration": {
        "authenticationSubject": "CLIENT",
        "authnMethod": "PLUGIN",
        "pluginName": "alibabacloudPluginCredentialProvider"
    },
    "httpConfiguration": {
        "connectTimeout": 5000,
        "readTimeout": 10000
    }
}
```

### 配置项说明

| 配置项 | 类型 | 是否必填 | 说明 |
|--------|------|----------|------|
| idaasInstanceId | string | 是 | IDaaS 实例 ID |
| clientId | string | 是 | 用于认证的客户端 ID |
| issuer | string | 是 | OAuth2 颁发者 URL |
| tokenEndpoint | string | 是 | OAuth2 令牌端点 URL |
| scope | string | 否 | 请求的权限范围 |
| openApiEndpoint | string | 是 | 阿里云 EIAM OpenAPI 端点 |
| authnConfiguration | object | 是 | 认证配置 |
| httpConfiguration | object | 否 | HTTP 客户端配置 |

### 插件配置

使用本插件时，需将 `authnMethod` 设置为 `PLUGIN`，并指定插件名称：

```json
{
    "authnConfiguration": {
        "authenticationSubject": "CLIENT",
        "authnMethod": "PLUGIN",
        "pluginName": "alibabacloudPluginCredentialProvider"
    }
}
```
更详细的配置信息，可参考[配置详情](https://help.aliyun.com/zh/idaas/eiam/developer-reference/environmental-preparation?spm=a2c4g.11186623.help-menu-111120.d_4_2_2_0_0.17011fb5KPNk5c)

## 支持与反馈

- **邮箱**：cloudidaas@list.alibaba-inc.com
- **问题反馈**：如有疑问或建议，请提交 Issue

## 开源许可

本项目遵循 [Apache License 2.0](LICENSE) 开源协议。
