package com.atoncode.app.domain.model

import kotlinx.serialization.Serializable

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class AgentMode(val label: String, val description: String) {
    BUILD("BUILD", "AI can make approved changes to project files."),
    PLAN("PLAN", "AI analyzes the project and creates a plan without modifying files.")
}

enum class ReasoningEffort(val label: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High")
}

enum class ContextStrategy(val label: String, val description: String) {
    SLIDING_WINDOW("Sliding Window", "Keep the most recent conversation messages up to your turn limit."),
    TOKEN_AWARE("Token-Aware Budget", "Fit recent messages within the model's known context window when available.")
}

enum class ApiProtocol(val label: String) {
    OPENAI_CHAT_COMPLETIONS("OpenAI Chat Completions"),
    OPENAI_RESPONSES("OpenAI Responses API"),
    ANTHROPIC_MESSAGES("Anthropic Messages API"),
    GOOGLE_GEMINI("Google Gemini API"),
    OLLAMA_LOCAL("Ollama API")
}

enum class ConnectionStatus(val label: String) {
    UNCONFIGURED("Not Configured"),
    CONFIGURED("Configured"),
    CONNECTING("Connecting"),
    CONNECTED("Connected"),
    INVALID_API_KEY("Invalid API Key"),
    MODEL_UNAVAILABLE("Model Unavailable"),
    RATE_LIMITED("Rate Limited"),
    QUOTA_EXCEEDED("Quota Exceeded"),
    NETWORK_ERROR("Network Error"),
    ENDPOINT_ERROR("Endpoint Error"),
    UNSUPPORTED_PROTOCOL("Unsupported Protocol"),
    ERROR("Connection Error")
}

enum class ToolExecutionStatus(val label: String) {
    THINKING("Thinking"),
    READING_FILE("Reading file"),
    SEARCHING_PROJECT("Searching project"),
    WRITING_FILE("Writing file"),
    EDITING_FILE("Editing file"),
    RUNNING_COMMAND("Running command"),
    WAITING_APPROVAL("Waiting for approval"),
    COMPLETED("Completed"),
    FAILED("Failed")
}

enum class PermissionCategory(val label: String, val description: String) {
    READ_FILES("Read project files", "Allow reading files inside the active project folder"),
    WRITE_FILES("Write project files", "Allow creating or modifying files inside the project"),
    DELETE_FILES("Delete files", "Allow deleting files or directories inside the project"),
    EXECUTE_COMMANDS("Execute commands", "Allow executing supported shell/runtime commands"),
    EXTERNAL_FILES("Access external files", "Allow accessing files outside the active project folder"),
    NETWORK_REQUESTS("Network requests", "Allow outbound web search or external HTTP requests"),
    MCP_TOOLS("MCP tool execution", "Allow invoking tools exposed by connected MCP servers")
}

enum class PermissionDecision(val label: String) {
    ALLOW_ONCE("Allow once"),
    ALWAYS_ALLOW("Always allow"),
    DENY("Deny")
}

enum class FileSortOrder(val label: String) {
    NAME_ASC("Name (A–Z)"),
    DATE_DESC("Date (Newest)"),
    SIZE_DESC("Size (Largest)")
}

@Serializable
data class FileNode(
    val name: String,
    val relativePath: String,
    val uriString: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val extension: String,
    val lastModified: Long,
    val canRead: Boolean = true,
    val canWrite: Boolean = true
)

data class FileReadResult(
    val node: FileNode,
    val content: String = "",
    val isBinary: Boolean = false,
    val isTooLarge: Boolean = false,
    val encodingName: String = "UTF-8",
    val usesCrLf: Boolean = false
)

data class FolderInspectionSummary(
    val folderName: String,
    val displayPath: String,
    val topLevelCount: Int,
    val detectedMarkers: List<String>
)

data class ProviderPreset(
    val id: String,
    val name: String,
    val category: String,
    val baseUrl: String,
    val protocol: ApiProtocol,
    val supportedProtocols: List<ApiProtocol> = listOf(protocol),
    val supportsModelDiscovery: Boolean,
    val supportsStreaming: Boolean = true,
    val supportsToolCalling: Boolean = true,
    val isLocal: Boolean = false,
    val isCustom: Boolean = false,
    val requiresApiKey: Boolean = !isLocal,
    val capabilitiesNotes: String = ""
)
