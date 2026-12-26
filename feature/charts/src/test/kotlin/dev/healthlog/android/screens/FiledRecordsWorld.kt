package dev.healthlog.android.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.healthlog.android.repositories.series
import dev.healthlog.android.repositories.suggest
import dev.healthlog.android.screens.labs.LabScanPDF
import dev.healthlog.android.screens.labs.LabScanPage
import dev.healthlog.android.stores.thumbnail
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.toByteString

// An invented vault and an invented list of visits on top of [RecordsWorld].

internal const val DOCUMENTS = "documents/inbound"

private fun inbound(id: String, kind: String, title: String?, day: String, more: String = "") =
    """{"id":"$id","kind":"$kind","title":${if (title == null) "null" else "\"$title\""},"filename":"scan-$id.pdf","mimeType":"application/pdf","byteSize":184320,"status":"STORED","documentDate":"$day","factCount":0,"pendingCount":0,"conditionLinks":[],"servingClass":"inline","createdAt":"${day}T10:00:00.000Z","updatedAt":"${day}T10:00:00.000Z"$more}"""

private const val KNEE = ""","conditionLinks":[{"episodeId":"c1","name":"Kniebeschwerden"}]"""

private val labReport = inbound("d5", "LAB_RESULT", "Laborbericht", "2026-11-18", ""","hasThumbnail":true,"hasContentIndex":true,"contentIndexSource":"vision","factCount":3,"pendingCount":2""")
private val knee = inbound("d1", "IMAGING", "Befund Knie", "2026-11-12", """$KNEE,"hasThumbnail":true""").replace("application/pdf", "image/jpeg")

private val vault = listOf(
    labReport, knee,
    inbound("d4", "DOCTOR_REPORT", "Bericht der Orthopädie mit Verlauf seit dem Frühjahr und Empfehlung zur Physiotherapie", "2026-10-02", ""","status":"EXTRACTING""""),
    inbound("d6", "DISCHARGE_LETTER", null, "2024-05-01"),
)

private fun usage(used: Long = 41_000_000, assist: Boolean = false, deleted: Int = 2) =
    """{"usedBytes":$used,"quotaBytes":100000000,"maxFileBytes":20971520,"acceptedExtensions":[".pdf",".jpg",".png"],"linkedEpisodes":[{"episodeId":"c1","name":"Kniebeschwerden"}],"assistAvailable":$assist,"contentIndex":{"enabled":$assist,"indexedCount":3,"totalCount":4},"deletedCount":$deleted}"""

private const val FACTS = """[
    {"id":"f1","factType":"OBSERVATION","status":"PENDING","confidence":0.97,"needsReview":false,"data":{"label":"LDL-Cholesterin","value":131,"unit":"mg/dl","date":"2026-11-18"},"provenance":{"sourceText":"LDL-Cholesterin 131 mg/dl","anchored":true,"page":1,"confidence":0.97},"biomarkerId":"ldl"},
    {"id":"f2","factType":"CONDITION","status":"PENDING","confidence":0.6,"needsReview":true,"data":{"label":"Hypercholesterinämie"},"provenance":{"sourceText":"V. a. Hypercholesterinämie","anchored":false,"page":1,"confidence":0.6},"biomarkerId":null},
    {"id":"f3","factType":"OBSERVATION","status":"APPROVED","confidence":0.99,"needsReview":false,"data":{"label":"TSH","value":1.2,"unit":"mIU/l"},"biomarkerId":"tsh"}]"""

/** The page of a letter as a picture: lines where the text would be. */
internal fun paper(width: Int = 420, height: Int = 594): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
    val canvas = Canvas(this).apply { drawColor(Color.WHITE) }
    val ink = Paint().apply { color = Color.DKGRAY }
    canvas.drawRect(width * 0.1f, height * 0.08f, width * 0.6f, height * 0.12f, ink)
    for (line in 0 until 14) canvas.drawRect(width * 0.1f, height * (0.2f + line * 0.05f), width * (if (line % 4 == 3) 0.5f else 0.9f), height * (0.2f + line * 0.05f) + 4, ink)
}

internal fun Bitmap.jpeg(): ByteArray = ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()

internal fun RecordsWorld.withVault(assist: Boolean = false, used: Long = 41_000_000, deleted: Int = 2): RecordsWorld = apply {
    val page = paper()
    val pdf = LabScanPDF.of(List(3) { LabScanPage(page.jpeg().toByteString(), page.width, page.height) }).toByteArray()
    instead["GET $DOCUMENTS"] = 200 to """{"documents":[${vault.joinToString(",")}],"nextCursor":null}"""
    instead["$DOCUMENTS/usage"] = 200 to usage(used, assist, deleted)
    instead["$DOCUMENTS/deleted"] = 200 to """{"documents":[{"id":"x1","kind":"DOCTOR_REPORT","title":"Alter Arztbrief","deletedAt":"2026-11-25T08:00:00Z","purgeAt":"2026-12-25T08:00:00Z"},{"id":"x2","kind":"OTHER","filename":"unbenannt.pdf","deletedAt":"2026-11-20T08:00:00Z","purgeAt":"2026-12-20T08:00:00Z"}],"graceDays":30}"""
    for (row in vault) {
        val id = row.substringAfter("\"id\":\"").substringBefore('"')
        instead["GET $DOCUMENTS/$id"] = 200 to row.dropLast(1) + ""","facts":[],"related":[]}"""
        files["$DOCUMENTS/$id/original"] = if (id == "d1") "image/jpeg" to page.jpeg() else "application/pdf" to pdf
        files["$DOCUMENTS/$id/thumbnail"] = "image/jpeg" to page.jpeg()
    }
    instead["GET $DOCUMENTS/d5"] = 200 to labReport.dropLast(1) +
        ""","summary":"Ein Blutbild mit Fettwerten vom November. Das LDL-Cholesterin liegt über dem Bereich des Labors, die übrigen Werte sind unauffällig.","facts":$FACTS,"related":[{"kind":"medication","id":"m1","label":"Vitamin D3"}],"imagingLinks":[{"examId":"e1","modality":"MRI","bodyPart":"Knie","side":"RIGHT","performedAt":"2026-11-12T00:00:00.000Z"}]}"""
    instead["GET $DOCUMENTS/d5/chat"] = 200 to """{"conversations":[{"id":"k1","title":"Laborbericht","createdAt":"2026-11-20T08:00:00Z","updatedAt":"2026-11-20T08:00:05Z"}]}"""
    instead["GET $DOCUMENTS/d5/chat?conversationId=k1"] = 200 to """{"id":"k1","title":"Laborbericht","createdAt":"2026-11-20T08:00:00Z","updatedAt":"2026-11-20T08:00:05Z","messages":[{"id":"q1","role":"user","content":"Welcher Wert liegt außerhalb?","createdAt":"2026-11-20T08:00:00Z"},{"id":"a1","role":"assistant","content":"Das LDL-Cholesterin mit 131 mg/dl. Der Bericht nennt als Grenze 116 mg/dl.","createdAt":"2026-11-20T08:00:05Z"}]}"""
    instead["illness/episodes"] = 200 to """[{"id":"c1","label":"Kniebeschwerden","type":"INJURY","lifecycle":"CHRONIC_ONGOING","onsetAt":"2026-03-01T00:00:00Z"},{"id":"c2","label":"Heuschnupfen","type":"ALLERGY","lifecycle":"CHRONIC_ONGOING","onsetAt":"2024-04-01T00:00:00Z"}]"""
    instead["encounters/suggest"] = 200 to """{"kind":"many","encounters":[{"id":"v2","occurredAt":"2026-11-18T07:00:00Z","kind":"SPECIALIST","practitionerName":"Dr. Beispiel"},{"id":"v3","occurredAt":"2026-11-16T10:30:00Z","kind":"ROUTINE"}]}"""
}

/** The person agreed that the server reads documents with a model. */
internal fun RecordsWorld.readsDocuments(): RecordsWorld = apply {
    container.aiConsentStore.grantServerManaged()
    runBlocking { container.aiProviderStore.load() }
}

/** The laboratory report as it is before a model has read it: then the page offers to. */
internal fun RecordsWorld.withoutSummary(): RecordsWorld = apply {
    val key = "GET $DOCUMENTS/d5"
    instead[key] = 200 to checkNotNull(instead[key]).second.replace(Regex(""","summary":"[^"]*""""), "")
}

private const val DOCTOR = """{"id":"p1","name":"Dr. Beispiel","specialty":"Orthopädie","practice":"Praxis am Park"}"""

private fun visit(id: String, at: String, status: String, kind: String, more: String = "") = """{"id":"$id","occurredAt":"$at","status":"$status","kind":"$kind"$more}"""

private val control = visit("v1", "2026-12-04T08:30:00Z", "PLANNED", "SPECIALIST", ""","practitioner":$DOCTOR,"reason":"Kontrolle nach dem MRT\n\nBefund mitbringen","series":{"id":"s1","title":"Physiotherapie Knie","sessionNumber":3,"plannedSessions":6},"questions":[{"id":"q1","text":"Darf ich wieder laufen?","done":true},{"id":"q2","text":"Wie lange noch die Schiene, auch nachts?","done":false}]""")
private val surgery = visit("v4", "2025-06-20T06:00:00Z", "DONE", "PROCEDURE", ""","practitioner":$DOCTOR,"bodySite":"Knie","laterality":"RIGHT","outcome":"Ohne Komplikationen."""")

internal fun RecordsWorld.withVisits(): RecordsWorld = apply {
    val links = ""","links":{"documents":[{"id":"d1","label":"Befund Knie","date":"2026-11-12"}],"labResults":[],"conditions":[{"id":"c1","label":"Kniebeschwerden"}]},"related":[{"kind":"document","id":"d1","label":"Befund Knie","date":"2026-11-12"},{"kind":"conditionEpisode","id":"c1","label":"Kniebeschwerden"},{"kind":"medication","id":"m1","label":"Ibuprofen 400"}]}"""
    val rows = listOf(
        control, visit("v6", "2027-01-11T14:00:00Z", "PLANNED", "PREVENTIVE"),
        visit("v2", "2026-11-18T07:00:00Z", "DONE", "SPECIALIST", ""","practitioner":$DOCTOR,"outcome":"Einriss im Innenmeniskus. Vorerst ohne Operation.""""),
        visit("v3", "2026-11-16T10:30:00Z", "CANCELLED", "ROUTINE", ""","practitioner":{"id":"p2","name":"Hausarztpraxis Dr. Muster und Dr. Beispiel am Marktplatz","specialty":null,"practice":null}"""), surgery,
    )
    instead["GET encounters"] = 200 to """{"upcoming":[${rows.take(2).joinToString(",")}],"past":[${rows.drop(2).joinToString(",")}]}"""
    for (row in rows) {
        val id = row.substringAfter("\"id\":\"").substringBefore('"')
        instead["GET encounters/$id"] = 200 to row.dropLast(1) + (if (id == "v1") links else ""","links":{"documents":[],"labResults":[],"conditions":[]},"related":[]}""")
        instead["PATCH encounters/$id"] = 200 to row
    }
    instead["POST encounters"] = 200 to visit("new", "2026-11-30T09:00:00Z", "DONE", "OTHER")
    instead["encounters/procedures"] = 200 to """{"procedures":[$surgery,${visit("v5", "2021-02-03T07:00:00Z", "DONE", "PROCEDURE", ""","practitioner":$DOCTOR""")}]}"""
    instead["GET practitioners"] = 200 to """[$DOCTOR,{"id":"p2","name":null,"specialty":"Allgemeinmedizin","practice":"Hausarztpraxis Markt","phone":"0800 555 010","location":"Marktplatz 1"}]"""
    instead["practitioners/suggestions"] = 200 to """{"practices":[{"practice":"Praxis am Park","location":"Parkstraße 4","phone":"0800 555 020"},{"practice":"Praxis am Ufer"}],"specialties":["Orthopädie","Augenheilkunde"]}"""
    instead["treatment-series"] = 200 to """{"series":[{"id":"s1","title":"Physiotherapie Knie","kind":"THERAPY","status":"active"}]}"""
}
