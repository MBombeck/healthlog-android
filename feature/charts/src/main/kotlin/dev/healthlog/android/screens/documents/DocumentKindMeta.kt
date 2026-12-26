package dev.healthlog.android.screens.documents

import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.util.localized

/** Symbol and words of a kind. No kind has a colour of its own. */
object DocumentKindMeta {
    /** The order everywhere: in the filter, in the menu for several at once and in the form. */
    val order: List<DocumentKind> = listOf(
        DocumentKind.doctorReport, DocumentKind.labResult, DocumentKind.imaging, DocumentKind.dischargeLetter,
        DocumentKind.prescription, DocumentKind.sickNote, DocumentKind.referral, DocumentKind.vaccination, DocumentKind.insurance, DocumentKind.other,
    )

    fun label(kind: DocumentKind): String = when (kind) {
        DocumentKind.doctorReport -> localized("documents.kind.doctorReport")
        DocumentKind.dischargeLetter -> localized("documents.kind.dischargeLetter")
        DocumentKind.labResult -> localized("documents.kind.labResult")
        DocumentKind.imaging -> localized("documents.kind.imaging")
        DocumentKind.prescription -> localized("documents.kind.prescription")
        DocumentKind.sickNote -> localized("documents.kind.sickNote")
        DocumentKind.referral -> localized("documents.kind.referral")
        DocumentKind.insurance -> localized("documents.kind.insurance")
        DocumentKind.vaccination -> localized("documents.kind.vaccination")
        DocumentKind.other -> localized("documents.kind.other")
    }

    fun icon(kind: DocumentKind): String = when (kind) {
        DocumentKind.doctorReport -> "stethoscope"
        DocumentKind.dischargeLetter -> "doc.text"
        DocumentKind.labResult -> "testtube.2"
        DocumentKind.imaging -> "photo.on.rectangle"
        DocumentKind.prescription -> "pills"
        DocumentKind.sickNote -> "thermometer.medium"
        DocumentKind.referral -> "arrow.left.arrow.right"
        DocumentKind.insurance -> "checkmark.shield"
        DocumentKind.vaccination -> "syringe"
        DocumentKind.other -> "doc"
    }
}

// inlined: labelKey: label, which is already in words
