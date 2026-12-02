package com.qgming.zlib.core.data.download

import com.qgming.zlib.core.common.AppError
import com.qgming.zlib.core.common.DomainStatus
import com.qgming.zlib.core.common.R as TextR
import com.qgming.zlib.core.common.appText

internal fun downloadHttpError(code: Int, eapi: Boolean, body: String, diamwall: Boolean = false): AppError {
    if (eapi) {
        if (diamwall || code == 513 || code == 517) return AppError.DomainBlocked(DomainStatus.DIAMWALL)
        val message = DownloadLinkParser.failureMessage(body)?.lowercase().orEmpty()
        val disallow = DownloadLinkParser.disallowMessage(body)
        val combined = listOfNotNull(
            message.takeIf(String::isNotBlank),
            disallow?.lowercase()?.takeIf(String::isNotBlank),
        ).joinToString(" ")
        if (combined.contains("daily limit") || combined.contains("daily download")) {
            return AppError.Quota(null, appText(TextR.string.text_daily_download_quota_exhausted))
        }
        if (code == 401 || combined.contains("please login") || combined.contains("invalid credentials")) return AppError.SessionExpired
        if (disallow != null) {
            return AppError.Unsupported(appText(TextR.string.text_book_download_unavailable))
        }
    }
    return when (code) {
        in 200..299 -> AppError.Parse(appText(TextR.string.text_no_download_url_was_returned_switch_domains_and_retry))
        502, 503, 504 -> AppError.Server(code, appText(TextR.string.text_service_temporarily_unavailable_http, code))
        else -> AppError.Server(code, appText(TextR.string.text_download_failed_http, code))
    }
}
