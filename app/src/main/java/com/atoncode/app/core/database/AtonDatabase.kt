package com.atoncode.app.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.atoncode.app.domain.model.ApiProtocol
import com.atoncode.app.domain.model.PermissionCategory
import com.atoncode.app.domain.model.PermissionDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        SessionEntity::class,
        MessageEntity::class,
        ProjectEntity::class,
        ProviderEntity::class,
        ApiKeyEntity::class,
        ModelEntity::class,
        ToolExecutionEntity::class,
        FileChangeEntity::class,
        PermissionRuleEntity::class,
        McpServerEntity::class,
        CustomCommandEntity::class,
        SkillEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AtonDatabase : RoomDatabase() {
    abstract fun sessionDao(): SessionDao
    abstract fun messageDao(): MessageDao
    abstract fun projectDao(): ProjectDao
    abstract fun providerDao(): ProviderDao
    abstract fun apiKeyDao(): ApiKeyDao
    abstract fun modelDao(): ModelDao
    abstract fun toolExecutionDao(): ToolExecutionDao
    abstract fun fileChangeDao(): FileChangeDao
    abstract fun permissionRuleDao(): PermissionRuleDao
    abstract fun mcpServerDao(): McpServerDao
    abstract fun customCommandDao(): CustomCommandDao
    abstract fun skillDao(): SkillDao

    companion object {
        @Volatile
        private var INSTANCE: AtonDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE projects ADD COLUMN description TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): AtonDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(context: Context): AtonDatabase {
            return Room.databaseBuilder(
                context,
                AtonDatabase::class.java,
                "aton_code.db"
            )
                .addMigrations(MIGRATION_1_2)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        CoroutineScope(Dispatchers.IO).launch {
                            INSTANCE?.let { seedDefaults(it) }
                        }
                    }
                })
                .build()
        }

        suspend fun seedDefaults(db: AtonDatabase) {
            val defaultProviders = listOf(
                ProviderEntity("anthropic", "Anthropic", "Frontier", "https://api.anthropic.com", ApiProtocol.ANTHROPIC_MESSAGES.name, supportsModelDiscovery = true),
                ProviderEntity("openai", "OpenAI", "Frontier", "https://api.openai.com/v1", ApiProtocol.OPENAI_CHAT_COMPLETIONS.name, supportsModelDiscovery = true),
                ProviderEntity("gemini", "Google Gemini", "Frontier", "https://generativelanguage.googleapis.com", ApiProtocol.GOOGLE_GEMINI.name, supportsModelDiscovery = true),
                ProviderEntity("openrouter", "OpenRouter", "Aggregator", "https://openrouter.ai/api/v1", ApiProtocol.OPENAI_CHAT_COMPLETIONS.name, supportsModelDiscovery = true),
                ProviderEntity("groq", "Groq", "Fast Inference", "https://api.groq.com/openai/v1", ApiProtocol.OPENAI_CHAT_COMPLETIONS.name, supportsModelDiscovery = true),
                ProviderEntity("deepseek", "DeepSeek", "Frontier", "https://api.deepseek.com/v1", ApiProtocol.OPENAI_CHAT_COMPLETIONS.name, supportsModelDiscovery = true),
                ProviderEntity("mistral", "Mistral", "Frontier", "https://api.mistral.ai/v1", ApiProtocol.OPENAI_CHAT_COMPLETIONS.name, supportsModelDiscovery = true),
                ProviderEntity("xai", "xAI", "Frontier", "https://api.x.ai/v1", ApiProtocol.OPENAI_CHAT_COMPLETIONS.name, supportsModelDiscovery = true),
                ProviderEntity("together", "Together AI", "Inference", "https://api.together.xyz/v1", ApiProtocol.OPENAI_CHAT_COMPLETIONS.name, supportsModelDiscovery = true),
                ProviderEntity("cerebras", "Cerebras", "Fast Inference", "https://api.cerebras.ai/v1", ApiProtocol.OPENAI_CHAT_COMPLETIONS.name, supportsModelDiscovery = true),
                ProviderEntity("fireworks", "Fireworks AI", "Inference", "https://api.fireworks.ai/inference/v1", ApiProtocol.OPENAI_CHAT_COMPLETIONS.name, supportsModelDiscovery = true),
                ProviderEntity("huggingface", "Hugging Face", "Inference", "https://api-inference.huggingface.co/v1", ApiProtocol.OPENAI_CHAT_COMPLETIONS.name, supportsModelDiscovery = false),
                ProviderEntity("perplexity", "Perplexity", "Search AI", "https://api.perplexity.ai", ApiProtocol.OPENAI_CHAT_COMPLETIONS.name, supportsModelDiscovery = false),
                ProviderEntity("ollama", "Ollama", "Local Server", "http://127.0.0.1:11434", ApiProtocol.OLLAMA_LOCAL.name, isLocal = true, supportsModelDiscovery = true),
                ProviderEntity("lmstudio", "LM Studio", "Local Server", "http://127.0.0.1:1234/v1", ApiProtocol.OPENAI_CHAT_COMPLETIONS.name, isLocal = true, supportsModelDiscovery = true)
            )
            db.providerDao().insertAllIgnore(defaultProviders)

            val defaultCommands = listOf(
                CustomCommandEntity("cmd_fix", "/fix", "Diagnose and repair bugs or failing logic", "Inspect the relevant files, pinpoint the root cause, and propose or apply a minimal verified fix."),
                CustomCommandEntity("cmd_explain", "/explain", "Explain architecture, symbols, or control flow", "Analyze the selected code or project structure and explain how it works clearly."),
                CustomCommandEntity("cmd_refactor", "/refactor", "Clean up and modularize code safely", "Refactor the target code for readability and maintainability without altering behavior."),
                CustomCommandEntity("cmd_review", "/review", "Audit code for bugs, edge cases, and security", "Perform a thorough code review focusing on correctness, edge cases, and security."),
                CustomCommandEntity("cmd_test", "/test", "Design or add unit tests", "Identify untested paths and write clean unit tests for the module."),
                CustomCommandEntity("cmd_build", "/build", "Implement a new feature end-to-end", "Design and implement the requested feature cleanly across affected files."),
                CustomCommandEntity("cmd_debug", "/debug", "Trace errors and stack traces", "Analyze symptoms, inspect related logs/code, and trace the underlying failure.")
            )
            db.customCommandDao().insertAllIgnore(defaultCommands)

            // Seed default conservative global permission rules
            val defaultRules = listOf(
                PermissionRuleEntity("global_read", PermissionCategory.READ_FILES.name, "GLOBAL", PermissionDecision.ALWAYS_ALLOW.name),
                PermissionRuleEntity("global_write", PermissionCategory.WRITE_FILES.name, "GLOBAL", PermissionDecision.ALLOW_ONCE.name),
                PermissionRuleEntity("global_delete", PermissionCategory.DELETE_FILES.name, "GLOBAL", PermissionDecision.ALLOW_ONCE.name),
                PermissionRuleEntity("global_exec", PermissionCategory.EXECUTE_COMMANDS.name, "GLOBAL", PermissionDecision.ALLOW_ONCE.name),
                PermissionRuleEntity("global_ext", PermissionCategory.EXTERNAL_FILES.name, "GLOBAL", PermissionDecision.DENY.name),
                PermissionRuleEntity("global_net", PermissionCategory.NETWORK_REQUESTS.name, "GLOBAL", PermissionDecision.ALLOW_ONCE.name),
                PermissionRuleEntity("global_mcp", PermissionCategory.MCP_TOOLS.name, "GLOBAL", PermissionDecision.ALLOW_ONCE.name)
            )
            defaultRules.forEach { db.permissionRuleDao().upsert(it) }
        }
    }
}
