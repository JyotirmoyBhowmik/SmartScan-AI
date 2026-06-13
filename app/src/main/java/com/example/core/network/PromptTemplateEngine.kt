package com.example.core.network

object PromptTemplateEngine {

    val templates = mapOf(
        "summarize" to "Summarize this {documentType} in {language}. Extract: title, date, key points (max {maxPoints}), action items. Output strict JSON: {schema}",
        "qa" to "Document context:\n{extractedText}\n\nUser question: {question}\nAnswer concisely in {language}. If the answer is not in the document, say so explicitly.",
        "classify" to "Classify this document into one of: {categories}. Confidence 0-1. Return JSON {label, confidence, reason}.",
        "translate" to "Translate this {documentType} from {sourceLang} to {targetLang}. Preserve formatting. Return only the translated text."
    )

    class MissingPromptVariableException(val variableName: String) : Exception("Missing required prompt template variable: $variableName")

    /**
     * Replaces placeholder keys (e.g., "{documentType}") with actual values from 'variables'.
     * Throws MissingPromptVariableException if any key in the template is not provided.
     */
    fun buildPrompt(templateKey: String, variables: Map<String, String>): String {
        val template = templates[templateKey] ?: throw IllegalArgumentException("Unknown template key: $templateKey")
        
        // Find all variables matching the curly braces pattern {variable}
        val regex = "\\{([^}]+)}".toRegex()
        val requiredVars = regex.findAll(template).map { it.groupValues[1] }.toSet()
        
        var filledPrompt = template
        for (req in requiredVars) {
            val value = variables[req] ?: throw MissingPromptVariableException(req)
            filledPrompt = filledPrompt.replace("{$req}", value)
        }
        
        return filledPrompt
    }
}
