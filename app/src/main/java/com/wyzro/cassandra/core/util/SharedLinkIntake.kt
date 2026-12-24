package com.wyzro.cassandra.core.util

object SharedLinkIntake {
    private val smsSchemes = setOf("sms", "smsto", "mms", "mmsto")

    fun isSmsScheme(scheme: String?): Boolean =
        scheme?.lowercase() in smsSchemes

    fun extractUrls(texts: List<String?>): List<String> =
        texts.filterNotNull()
            .flatMap { Urls.extract(it) }
            .distinct()
}
