package dev.healthlog.android.screens.documents

import dev.healthlog.android.models.documents.DocumentKind

object DocumentKindMeta {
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

// omitted: order, labelKey: the filter of the vault, which comes with the documents
