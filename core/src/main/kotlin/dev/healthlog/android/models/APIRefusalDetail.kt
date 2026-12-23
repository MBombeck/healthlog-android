package dev.healthlog.android.models

/** A refusal whose `meta` holds what the page that asked has to show. */
data class APIRefusalDetail(
    val status: Int,
    val code: String,
    /** The server's sentence, in English. */
    override val message: String,
    val meta: APIEnvelopeMeta,
) : Exception(message) {
    companion object {
        internal const val reportSelectionPath = "/api/auth/me/report-selection"
        internal const val documentUploadPath = "/api/documents/inbound"
        internal const val unknownLeavesCode = "report-selection.leaves.unknown"
        internal val channelTestPaths = listOf("/api/settings/webhook/test", "/api/settings/ntfy/test", "/api/settings/email/test")
        internal val privateOriginCodes: Set<String> = setOf("private_origin_not_approved", "private_origin_not_grantable")

        /** The reason of a `409` on an upload whose identical document is already stored. */
        internal const val duplicateExistsReason = "duplicateExists"

        /** Null when this route and code are not on the list. The end of the path counts, for a server below a path. */
        fun detail(path: String, status: Int, meta: APIEnvelopeMeta?, message: String): APIRefusalDetail? {
            if (meta == null) return null
            if (path.endsWith(documentUploadPath) && status == 409 && meta.reason == duplicateExistsReason && meta.existingId != null) {
                return APIRefusalDetail(status, meta.errorCode.orEmpty(), message, meta)
            }
            val code = meta.errorCode?.ifEmpty { null } ?: return null
            if (path.endsWith(reportSelectionPath) && code == unknownLeavesCode) return APIRefusalDetail(status, code, message, meta)
            if (channelTestPaths.any { path.endsWith(it) } && (status == 502 || code in privateOriginCodes)) {
                return APIRefusalDetail(status, code, message, meta)
            }
            return null
        }
    }
}
