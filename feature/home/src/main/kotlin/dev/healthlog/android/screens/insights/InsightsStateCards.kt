package dev.healthlog.android.screens.insights

/** When the overview shows its empty page. */
enum class InsightsEmptyState {
    needsData,
    ;

    companion object {
        /** Null while anything is still open, or anything has been recorded. */
        fun resolve(hasAnswer: Boolean, isLoading: Boolean, hasError: Boolean, hasRecordedData: Boolean): InsightsEmptyState? =
            if (!hasAnswer || isLoading || hasError || hasRecordedData) null else needsData
    }
}
