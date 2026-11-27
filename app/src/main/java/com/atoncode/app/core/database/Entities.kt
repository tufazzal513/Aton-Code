package com.atoncode.app.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val projectId: String? = null,
    val projectName: String? = null,
    val providerId: String,
    val modelId: String,
    val agentMode: String = "BUILD",
    val lastActivitySummary: String = "New session",
    val messageCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val role: String, // "user", "assistant", "system"
    val content: String,
    val attachmentSummary: String? = null,
    val isError: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val treeUri: String,
    val displayPath: String,
    val lastOpenedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "providers")
data class ProviderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String,
    val baseUrl: String,
    val protocol: String,
    val defaultModelId: String = "",
    val customModelId: String = "",
    val customHeadersJson: String = "",
    val isEnabled: Boolean = true,
    val isCustom: Boolean = false,
    val isLocal: Boolean = false,
    val supportsModelDiscovery: Boolean = true,
    val connectionStatus: String = "UNCONFIGURED",
    val lastTestedAt: Long? = null
)

@Entity(tableName = "api_keys")
data class ApiKeyEntity(
    @PrimaryKey val id: String,
    val providerId: String,
    val label: String,
    val encryptedValue: String,
    val maskedPreview: String,
    val isEnabled: Boolean = true,
    val isDefault: Boolean = false,
    val connectionStatus: String = "CONFIGURED",
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "models")
data class ModelEntity(
    @PrimaryKey val id: String,
    val providerId: String,
    val modelId: String,
    val displayName: String,
    val isCustom: Boolean = false,
    val isDefault: Boolean = false,
    val contextWindow: Int? = null
)

@Entity(tableName = "tool_executions")
data class ToolExecutionEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val messageId: String,
    val toolName: String,
    val argumentsJson: String,
    val resultText: String = "",
    val status: String,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

@Entity(tableName = "file_changes")
data class FileChangeEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val projectId: String,
    val filePath: String,
    val previousContent: String?,
    val newContent: String?,
    val operationType: String, // CREATE, EDIT, DELETE, RENAME
    val isUndone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "permission_rules")
data class PermissionRuleEntity(
    @PrimaryKey val id: String,
    val category: String,
    val scope: String, // "GLOBAL" or projectId
    val decision: String, // ALLOW_ONCE, ALWAYS_ALLOW, DENY
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "mcp_servers")
data class McpServerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val endpoint: String,
    val transport: String = "HTTP_SSE",
    val authHeader: String = "",
    val isEnabled: Boolean = true,
    val isConnected: Boolean = false,
    val discoveredToolsCount: Int = 0
)

@Entity(tableName = "custom_commands")
data class CustomCommandEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val promptInstructions: String,
    val isEnabled: Boolean = true
)

@Entity(tableName = "skills")
data class SkillEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val instructions: String,
    val isEnabled: Boolean = true
)
