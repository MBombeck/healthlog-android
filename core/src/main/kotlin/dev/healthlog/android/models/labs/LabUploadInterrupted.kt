package dev.healthlog.android.models.labs

/** The time in the background was over before the upload was. Swift declares it in `LabsOCRRepository.swift`. */
sealed class LabUploadInterrupted : Exception() {
    data object BackgroundTimeEnded : LabUploadInterrupted() { private fun readResolve(): Any = BackgroundTimeEnded }
}
