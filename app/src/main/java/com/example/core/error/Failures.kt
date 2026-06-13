package com.example.core.error

sealed class Failure(val message: String, val code: String? = null) {
    class NetworkFailure(message: String = "No internet connection") : Failure(message, "NET_ERROR")
    class TimeoutFailure(message: String = "Request timed out") : Failure(message, "TIMEOUT")
    class RateLimitFailure(message: String = "Gemini rate limit exceeded. Please wait.", val retryAfter: Long = 5000) : Failure(message, "RATE_LIMIT")
    class AuthFailure(message: String = "Authentication failed") : Failure(message, "AUTH_FAIL")
    class StorageFailure(message: String = "Storage error") : Failure(message, "STORAGE_FAIL")
    class ImageFailure(message: String = "Invalid or corrupted image") : Failure(message, "IMAGE_FAIL")
    class GeminiFailure(message: String = "Gemini API error") : Failure(message, "GEMINI_ERROR")
    class ValidationFailure(message: String, val field: String) : Failure(message, "VALIDATION_FAIL")
    class EncryptionFailure(message: String = "Encryption or decryption failed") : Failure(message, "ENCRYPTION_FAIL")
}
