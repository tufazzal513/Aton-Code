package com.atoncode.app.core.agent

import com.atoncode.app.core.database.PermissionRuleEntity
import com.atoncode.app.core.files.PathSanitizer
import com.atoncode.app.core.mcp.McpToolPermissionOverride
import com.atoncode.app.domain.model.AgentMode
import com.atoncode.app.domain.model.PermissionCategory
import com.atoncode.app.domain.model.PermissionDecision
import com.atoncode.app.domain.model.PermissionMode

enum class PermissionCheckOutcome {
    ALLOW,
    REQUIRE_APPROVAL,
    DENY
}

data class PermissionEvaluation(
    val outcome: PermissionCheckOutcome,
    val category: PermissionCategory,
    val reason: String,
    val isSensitivePath: Boolean = false,
    val isBulkOperation: Boolean = false
)

/**
 * Enforces agent execution permissions strictly at the executor layer.
 * Respects AgentMode (PLAN blocks all mutations), PermissionMode, per-project & global rules,
 * sensitive file path protection, bulk-change confirmation, and Phase 5 shell-execution lock.
 */
class AgentPermissionManager(
    private val rulesProvider: suspend () -> List<PermissionRuleEntity>,
    private val ruleSaver: suspend (PermissionRuleEntity) -> Unit,
    private val gitHubPermissionManager: com.atoncode.app.core.github.GitHubPermissionManager? = null,
    private val gitHubPermissionModeProvider: suspend () -> com.atoncode.app.core.github.GitHubPermissionMode = {
        com.atoncode.app.core.github.GitHubPermissionMode.ASK_EVERY_TIME
    }
) {
    companion object {
        private val SENSITIVE_EXACT_NAMES = setOf(
            ".env",
            ".env.local",
            ".env.production",
            ".env.development",
            "local.properties",
            "google-services.json",
            "secrets.properties",
            "service-account.json",
            "id_rsa",
            "id_ed25519"
        )

        private val SENSITIVE_EXTENSIONS = setOf(
            "keystore", "jks", "p12", "pfx", "pem", "key", "secret"
        )

        fun isSensitiveProjectPath(relativePath: String): Boolean {
            val segments = PathSanitizer.sanitizeRelativePath(relativePath) ?: return true
            if (segments.isEmpty()) return false
            if (segments.any { it.equals(".git", ignoreCase = true) }) return true
            val fileName = segments.last().lowercase()
            if (fileName in SENSITIVE_EXACT_NAMES || fileName.startsWith(".env.")) return true
            val ext = fileName.substringAfterLast('.', "")
            if (ext in SENSITIVE_EXTENSIONS) return true
            if (fileName.contains("keystore") || fileName.contains("credential")) return true
            return false
        }
    }

    suspend fun evaluate(
        tool: AgentTool,
        targetPaths: List<String>,
        agentMode: AgentMode,
        permissionMode: PermissionMode,
        projectId: String?,
        sessionApprovedCategories: Set<PermissionCategory> = emptySet(),
        mutatedFilesInTaskCount: Int = 0
    ): PermissionEvaluation {
        val kind = tool.operationKind
        val category = kind.defaultCategory

        // 1. Terminal command execution is disabled in Phase 5 regardless of rules.
        if (kind == ToolOperationKind.COMMAND || category == PermissionCategory.EXECUTE_COMMANDS) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.DENY,
                category = category,
                reason = "Command execution is disabled until Phase 6."
            )
        }

        // 2. Plan Mode strictly forbids all file modifications, creations, renames, or deletions.
        if (agentMode == AgentMode.PLAN && kind.isMutating) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.DENY,
                category = category,
                reason = "Plan Mode is read-only and cannot execute mutating actions (${tool.name})."
            )
        }

        // 2A. GitHub remote/API tools: evaluate using dedicated GitHubPermissionManager + agent permission mode
        if (tool is com.atoncode.app.core.github.GitHubAgentTool) {
            return evaluateGitHubTool(
                tool = tool,
                targetPaths = targetPaths,
                agentMode = agentMode,
                permissionMode = permissionMode,
                projectId = projectId,
                sessionApprovedCategories = sessionApprovedCategories
            )
        }

        // 2B. External Network / MCP tools do not target project filesystem paths; evaluate dedicated policy
        if (kind == ToolOperationKind.WEB_SEARCH || kind == ToolOperationKind.MCP_READ || kind == ToolOperationKind.MCP_ACTION) {
            return evaluateExternalTool(
                tool = tool,
                kind = kind,
                category = category,
                permissionMode = permissionMode,
                projectId = projectId,
                sessionApprovedCategories = sessionApprovedCategories
            )
        }

        // 3. Validate all paths confine cleanly inside the project root.
        if (targetPaths.any { PathSanitizer.sanitizeRelativePath(it) == null }) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.DENY,
                category = PermissionCategory.EXTERNAL_FILES,
                reason = "Blocked unsafe path outside active project root."
            )
        }

        val isSensitive = targetPaths.any { isSensitiveProjectPath(it) }
        val isBulk = kind.isMutating && (targetPaths.size > 1 || mutatedFilesInTaskCount >= 3)

        // 4. Read-Only Permission Mode strictly forbids all mutations.
        if (permissionMode == PermissionMode.ALLOW_READ_ONLY && kind.isMutating) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.DENY,
                category = category,
                reason = "Permission mode is set to Read Only; ${category.label} is blocked."
            )
        }

        // 5. Consult explicit project-scoped rules first, then global rules (DENY always takes effect).
        val rules = rulesProvider()
        val effectiveRule = findEffectiveRule(rules, category, projectId)
            ?: if (category in setOf(PermissionCategory.CREATE_FILES, PermissionCategory.EDIT_FILES, PermissionCategory.RENAME_FILES)) {
                findEffectiveRule(rules, PermissionCategory.WRITE_FILES, projectId)
            } else {
                null
            }

        if (effectiveRule?.decision == PermissionDecision.DENY.name) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.DENY,
                category = category,
                reason = "${category.label} is explicitly denied by your permission rules.",
                isSensitivePath = isSensitive,
                isBulkOperation = isBulk
            )
        }

        // 6. Sensitive paths & deletions ALWAYS require explicit confirmation unless explicitly denied above.
        if (isSensitive && kind.isMutating) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.REQUIRE_APPROVAL,
                category = category,
                reason = "Modifying protected/sensitive file requires explicit confirmation.",
                isSensitivePath = true,
                isBulkOperation = isBulk
            )
        }

        if (kind == ToolOperationKind.DELETE) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.REQUIRE_APPROVAL,
                category = PermissionCategory.DELETE_FILES,
                reason = "Delete operations always require explicit confirmation.",
                isSensitivePath = isSensitive,
                isBulkOperation = isBulk
            )
        }

        // 7. Sensitive files read protection (credentials/keystores/env files require approval even on read)
        if (isSensitive && !kind.isMutating) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.REQUIRE_APPROVAL,
                category = PermissionCategory.READ_FILES,
                reason = "Reading sensitive credential/config file requires explicit confirmation.",
                isSensitivePath = true
            )
        }

        // 8. Bulk mutations require confirmation unless Full Project Access is explicitly selected
        if (isBulk && permissionMode != PermissionMode.FULL_PROJECT_ACCESS) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.REQUIRE_APPROVAL,
                category = category,
                reason = "Bulk modification across multiple project files requires approval.",
                isBulkOperation = true
            )
        }

        // 9. Session-scoped "Always allow" grants from current task
        if (category in sessionApprovedCategories && permissionMode != PermissionMode.ASK_EVERY_TIME) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.ALLOW,
                category = category,
                reason = "Allowed for this session."
            )
        }

        // 10. Mode-specific default decision + rule overrides
        return when (permissionMode) {
            PermissionMode.ALLOW_READ_ONLY -> {
                if (effectiveRule?.decision == PermissionDecision.ALLOW_ONCE.name && !kind.isMutating) {
                    PermissionEvaluation(PermissionCheckOutcome.ALLOW, category, "Read allowed in Read-Only mode.")
                } else if (!kind.isMutating) {
                    PermissionEvaluation(PermissionCheckOutcome.ALLOW, category, "Read/search allowed in Read-Only mode.")
                } else {
                    PermissionEvaluation(PermissionCheckOutcome.DENY, category, "Read-Only mode blocks modifications.")
                }
            }
            PermissionMode.ASK_EVERY_TIME -> {
                if (!kind.isMutating && effectiveRule?.decision == PermissionDecision.ALWAYS_ALLOW.name) {
                    PermissionEvaluation(PermissionCheckOutcome.ALLOW, category, "Read/search rule is set to Always Allow.")
                } else {
                    PermissionEvaluation(
                        outcome = PermissionCheckOutcome.REQUIRE_APPROVAL,
                        category = category,
                        reason = "Ask Every Time requires confirmation for ${category.label}."
                    )
                }
            }
            PermissionMode.ALLOW_FILE_EDITING -> {
                PermissionEvaluation(
                    outcome = PermissionCheckOutcome.ALLOW,
                    category = category,
                    reason = "${category.label} allowed under Allow File Editing mode."
                )
            }
            PermissionMode.FULL_PROJECT_ACCESS -> {
                PermissionEvaluation(
                    outcome = PermissionCheckOutcome.ALLOW,
                    category = category,
                    reason = "${category.label} allowed under Full Project Access."
                )
            }
        }
    }

    private suspend fun evaluateExternalTool(
        tool: AgentTool,
        kind: ToolOperationKind,
        category: PermissionCategory,
        permissionMode: PermissionMode,
        projectId: String?,
        sessionApprovedCategories: Set<PermissionCategory>
    ): PermissionEvaluation {
        if (permissionMode == PermissionMode.ALLOW_READ_ONLY && kind.isMutating) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.DENY,
                category = category,
                reason = "Permission mode is set to Read Only; ${category.label} action '${tool.name}' is blocked."
            )
        }

        val mcpOverride = (tool as? McpAgentTool)?.registered?.permissionOverride
        if (mcpOverride == McpToolPermissionOverride.DENY) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.DENY,
                category = category,
                reason = "MCP tool '${tool.name}' is explicitly denied in MCP tool permissions."
            )
        }

        val rules = rulesProvider()
        val effectiveRule = findEffectiveRule(rules, category, projectId)
        if (effectiveRule?.decision == PermissionDecision.DENY.name) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.DENY,
                category = category,
                reason = "${category.label} is explicitly denied by your permission rules."
            )
        }

        if (mcpOverride == McpToolPermissionOverride.ALWAYS_ALLOW) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.ALLOW,
                category = category,
                reason = "Allowed by per-tool MCP permission setting."
            )
        }

        if (category in sessionApprovedCategories && permissionMode != PermissionMode.ASK_EVERY_TIME) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.ALLOW,
                category = category,
                reason = "Allowed for this session."
            )
        }

        if (effectiveRule?.decision == PermissionDecision.ALWAYS_ALLOW.name &&
            permissionMode != PermissionMode.ASK_EVERY_TIME
        ) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.ALLOW,
                category = category,
                reason = "${category.label} rule is set to Always Allow."
            )
        }

        return when (permissionMode) {
            PermissionMode.FULL_PROJECT_ACCESS -> PermissionEvaluation(
                outcome = PermissionCheckOutcome.ALLOW,
                category = category,
                reason = "${category.label} allowed under Full Project Access."
            )
            PermissionMode.ASK_EVERY_TIME -> {
                if (!kind.isMutating && effectiveRule?.decision == PermissionDecision.ALWAYS_ALLOW.name) {
                    PermissionEvaluation(PermissionCheckOutcome.ALLOW, category, "${category.label} rule is Always Allow.")
                } else {
                    PermissionEvaluation(
                        outcome = PermissionCheckOutcome.REQUIRE_APPROVAL,
                        category = category,
                        reason = "Confirm external ${category.label} call: ${tool.name}."
                    )
                }
            }
            PermissionMode.ALLOW_FILE_EDITING, PermissionMode.ALLOW_READ_ONLY -> {
                if (effectiveRule?.decision == PermissionDecision.ALWAYS_ALLOW.name && !kind.isMutating) {
                    PermissionEvaluation(PermissionCheckOutcome.ALLOW, category, "${category.label} rule is Always Allow.")
                } else {
                    PermissionEvaluation(
                        outcome = PermissionCheckOutcome.REQUIRE_APPROVAL,
                        category = category,
                        reason = "External ${category.label} invocation requires confirmation."
                    )
                }
            }
        }
    }

    private suspend fun evaluateGitHubTool(
        tool: com.atoncode.app.core.github.GitHubAgentTool,
        targetPaths: List<String>,
        agentMode: AgentMode,
        permissionMode: PermissionMode,
        projectId: String?,
        sessionApprovedCategories: Set<PermissionCategory>
    ): PermissionEvaluation {
        val kind = tool.operationKind
        val category = kind.defaultCategory
        val ghCat = tool.githubCategory
        val forceExplicit = tool.name == "github_delete_branch" || ghCat.alwaysRequireExplicitApproval

        if (agentMode == AgentMode.PLAN && (kind.isMutating || ghCat.isMutating)) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.DENY,
                category = category,
                reason = "Plan Mode is read-only and blocks ${tool.name}."
            )
        }

        if (permissionMode == PermissionMode.ALLOW_READ_ONLY && (kind.isMutating || ghCat.isMutating)) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.DENY,
                category = category,
                reason = "Agent Permission Mode is Read Only; ${ghCat.label} is blocked."
            )
        }

        val rules = rulesProvider()
        val effectiveAgentRule = findEffectiveRule(rules, category, projectId)
        if (effectiveAgentRule?.decision == PermissionDecision.DENY.name) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.DENY,
                category = category,
                reason = "${category.label} is denied by agent permission rules."
            )
        }

        val repoFullName = targetPaths.firstOrNull()
            ?.substringBefore(':')
            ?.substringBefore('#')
            ?.takeIf { '/' in it && !it.startsWith("gist:") }
            ?.split('/')
            ?.take(2)
            ?.joinToString("/")

        val ghMode = gitHubPermissionModeProvider()
        val ghMgr = gitHubPermissionManager
        if (ghMgr != null) {
            val ghResult = ghMgr.evaluate(
                category = ghCat,
                repoFullName = repoFullName,
                mode = ghMode,
                agentMode = agentMode,
                forceExplicitApproval = forceExplicit
            )
            return when (ghResult.outcome) {
                com.atoncode.app.core.github.GitHubPermissionOutcome.DENY -> PermissionEvaluation(
                    outcome = PermissionCheckOutcome.DENY,
                    category = category,
                    reason = ghResult.reason,
                    isSensitivePath = !ghResult.allowAlwaysOption
                )
                com.atoncode.app.core.github.GitHubPermissionOutcome.REQUIRE_APPROVAL -> PermissionEvaluation(
                    outcome = PermissionCheckOutcome.REQUIRE_APPROVAL,
                    category = category,
                    reason = ghResult.reason,
                    isSensitivePath = !ghResult.allowAlwaysOption
                )
                com.atoncode.app.core.github.GitHubPermissionOutcome.ALLOW -> PermissionEvaluation(
                    outcome = PermissionCheckOutcome.ALLOW,
                    category = category,
                    reason = ghResult.reason
                )
            }
        }

        if (!ghCat.isMutating) {
            return PermissionEvaluation(PermissionCheckOutcome.ALLOW, category, "GitHub read allowed.")
        }
        if (forceExplicit || permissionMode == PermissionMode.ASK_EVERY_TIME) {
            return PermissionEvaluation(
                outcome = PermissionCheckOutcome.REQUIRE_APPROVAL,
                category = category,
                reason = "GitHub operation '${tool.name}' requires explicit user confirmation.",
                isSensitivePath = forceExplicit
            )
        }
        if (category in sessionApprovedCategories || effectiveAgentRule?.decision == PermissionDecision.ALWAYS_ALLOW.name) {
            return PermissionEvaluation(PermissionCheckOutcome.ALLOW, category, "GitHub category pre-approved.")
        }
        return PermissionEvaluation(
            outcome = PermissionCheckOutcome.REQUIRE_APPROVAL,
            category = category,
            reason = "Confirm GitHub action: ${tool.name}."
        )
    }

    suspend fun persistRuleDecision(
        category: PermissionCategory,
        scope: String,
        decision: PermissionDecision
    ) {
        val ruleId = "${scope.lowercase()}_${category.name.lowercase()}"
        ruleSaver(
            PermissionRuleEntity(
                id = ruleId,
                category = category.name,
                scope = scope,
                decision = decision.name
            )
        )
    }

    private fun findEffectiveRule(
        rules: List<PermissionRuleEntity>,
        category: PermissionCategory,
        projectId: String?
    ): PermissionRuleEntity? {
        if (!projectId.isNullOrBlank()) {
            rules.firstOrNull { it.scope == projectId && it.category == category.name }?.let { return it }
        }
        return rules.firstOrNull { it.scope == "GLOBAL" && it.category == category.name }
    }
}
