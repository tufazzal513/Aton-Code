package com.atoncode.app.core.agent

import com.atoncode.app.core.ai.ProviderToolDefinition
import com.atoncode.app.domain.model.AgentMode

/**
 * Central registry exposing all 21 built-in ATON CODE project tools.
 */
class AgentToolRegistry(
    customTools: List<AgentTool> = createInspectionReadAndAnalysisTools() + createMutationTools()
) {
    private val toolsByName: LinkedHashMap<String, AgentTool> = linkedMapOf<String, AgentTool>().apply {
        customTools.forEach { put(it.name, it) }
    }

    fun allTools(): List<AgentTool> = toolsByName.values.toList()

    fun getTool(name: String): AgentTool? = toolsByName[name]

    fun toolsForMode(mode: AgentMode): List<AgentTool> = when (mode) {
        AgentMode.PLAN -> allTools().filter { !it.operationKind.isMutating }
        AgentMode.BUILD -> allTools()
    }

    fun providerDefinitionsForMode(mode: AgentMode): List<ProviderToolDefinition> =
        toolsForMode(mode).map { it.toProviderDefinition() }
}
