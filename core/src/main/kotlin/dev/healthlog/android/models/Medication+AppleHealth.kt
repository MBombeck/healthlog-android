package dev.healthlog.android.models

/** Read from the health data of an iPhone and only a copy here: its doses come from there alone. */
val Medication.isAppleHealthMirrored: Boolean
    get() = externalSource == IntakeSource.AppleHealth.wireValue

/** Whether a dose may be entered by hand. Not for a mirrored one, or it would count twice, and not where the server offers no intake. */
val Medication.allowsManualDoseLogging: Boolean
    get() = !isAppleHealthMirrored && offersIntakeActions

// omitted: withAppleHealthProvenance: the upload of the medications of an iPhone
