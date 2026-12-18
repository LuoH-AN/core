package com.maxrave.kotlinytmusicscraper.potoken

internal class PoTokenException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

internal data class PoTokenResult(
    val playerRequestPoToken: String,
    val streamingDataPoToken: String,
    val visitorData: String,
)
