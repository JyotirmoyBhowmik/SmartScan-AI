package com.example.core.utils

import org.json.JSONObject

object Validators {

    /**
     * Valdidates image size and format.
     * size ≤ 20MB, format in [jpg, png, webp, heic, pdf]
     */
    fun validateImageFile(sizeBytes: Long, extension: String): Either<String, Unit> {
        val formats = listOf("jpg", "jpeg", "png", "webp", "heic", "pdf")
        val cleanExt = extension.lowercase().replace(".", "")
        
        if (sizeBytes > 20 * 1024 * 1024) {
            return Either.Left("File size exceeds 20MB limit.")
        }
        if (!formats.contains(cleanExt)) {
            return Either.Left("Unsupported image format: .$cleanExt. Expected: ${formats.joinToString { ".$it" }}")
        }
        return Either.Right(Unit)
    }

    /**
     * PIN validation: exactly 6 digits, not all same, not sequential.
     */
    fun validatePIN(pin: String): Either<String, String> {
        if (pin.length != 6) {
            return Either.Left("PIN must be exactly 6 digits.")
        }
        if (!pin.all { it.isDigit() }) {
            return Either.Left("PIN must contain only digits.")
        }
        
        // Not all same (e.g. 111111)
        if (pin.all { it == pin[0] }) {
            return Either.Left("PIN cannot be all the same digits.")
        }
        
        // Not sequential (e.g. 123456, 654321, 012345)
        val isAscending = (0..4).all { i -> pin[i].toString().toInt() + 1 == pin[i + 1].toString().toInt() }
        val isDescending = (0..4).all { i -> pin[i].toString().toInt() - 1 == pin[i + 1].toString().toInt() }
        
        if (isAscending || isDescending) {
            return Either.Left("PIN cannot be sequential digits.")
        }
        
        return Either.Right(pin)
    }

    /**
     * Document name validation: 1-80 characters, no path traversal (../, \\, /), no null bytes.
     */
    fun validateDocName(name: String): Either<String, String> {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.length > 80) {
            return Either.Left("Document name must be between 1 and 80 characters.")
        }
        if (trimmed.contains("..") || trimmed.contains("/") || trimmed.contains("\\")) {
            return Either.Left("Document name cannot contains path traversal characters like '/', '\\', or '..'.")
        }
        if (trimmed.contains("\u0000")) {
            return Either.Left("Document name cannot contain null characters.")
        }
        return Either.Right(trimmed)
    }

    /**
     * API response JSON validation: valid JSON format and contains defined keys.
     */
    fun validateGeminiJSON(raw: String, requiredKeys: List<String>): Either<String, String> {
        try {
            // Strip any md markdown backticks
            var clean = raw.trim()
            if (clean.startsWith("```json")) {
                clean = clean.removePrefix("```json")
                if (clean.endsWith("```")) {
                    clean = clean.removeSuffix("```")
                }
            } else if (clean.startsWith("```")) {
                clean = clean.removePrefix("```")
                if (clean.endsWith("```")) {
                    clean = clean.removeSuffix("```")
                }
            }
            clean = clean.trim()
            
            val jsonObject = JSONObject(clean)
            for (key in requiredKeys) {
                if (!jsonObject.has(key)) {
                    return Either.Left("Missing required JSON key: $key")
                }
                val value = jsonObject.get(key)
                if (value == null || value == JSONObject.NULL || (value is String && value.trim().isEmpty())) {
                    return Either.Left("JSON key '$key' has empty or invalid value")
                }
            }
            return Either.Right(clean)
        } catch (e: Exception) {
            return Either.Left("Invalid JSON output syntax: ${e.localizedMessage}")
        }
    }

    /**
     * Prompt variable validation: all required keys present, not empty, and length <= 1000.
     */
    fun validatePromptVars(vars: Map<String, String>, required: List<String>): Either<String, Map<String, String>> {
        for (req in required) {
            val value = vars[req]
            if (value == null || value.trim().isEmpty()) {
                return Either.Left("Missing or empty required prompt variable: '$req'")
            }
        }
        for ((key, value) in vars) {
            if (value.length > 1000) {
                return Either.Left("Prompt variable '$key' exceeds the maximum limit of 1000 characters.")
            }
        }
        return Either.Right(vars)
    }
}
