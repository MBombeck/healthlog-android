package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationWireDTO
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.util.hlJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** A medication as the server lists it: tablets, once a day at 08:00. */
internal fun served(category: String = "OTHER", ends: String? = null, dosesPerUnit: Int? = null, oneShot: Boolean = false, extra: String = "", dose: String = "400 mg"): Medication {
    val start = if (ends != null || oneShot) "\"2026-11-01\"" else "null"
    return hlJson.decodeFromString<MedicationWireDTO>(
        """{"id":"m","name":"Substanz A","dose":"$dose","treatmentClass":"GENERIC","dosesPerUnit":$dosesPerUnit,"unitsPerDose":1,"active":true,"notificationsEnabled":true,
        "startsOn":$start,"endsOn":${if (oneShot) start else ends?.let { "\"$it\"" }},"oneShot":$oneShot,"asNeeded":false,"trackIntake":true,"category":"$category"$extra,
        "schedules":[{"windowStart":"08:00","windowEnd":"08:00","timesOfDay":["08:00"],"rrule":"FREQ=DAILY","scheduleType":"SCHEDULED"}]}""",
    ).toDomain()
}

/** The editor as it opens on a medication. */
internal fun draft(of: Medication) = MedicationEditDraft(EditMedicationFormState.from(of))

/** A patch as it goes out. */
internal fun body(patch: MedicationsRepository.MedicationPatch): JsonObject = hlJson.encodeToJsonElement(MedicationsRepository.MedicationPatch.serializer(), patch).jsonObject
