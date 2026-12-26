package dev.healthlog.android.screens.medications

/** What a server answers about a medication whose journals are filled: the effect, the side effects, the doses and pens of an injection, a composition. */
internal object MedicationJournals {
    fun answer(path: String): String? = when {
        path == "/api/medications/tru" -> trulicity
        path == "/api/medications/vit" -> vitamin
        path == "/api/nutrients/catalog" -> catalog
        path == "/api/insights/glp1-plateau" ->
            """{"plateau":{"drug":"Trulicity","doseValue":1.5,"doseUnit":"mg","doseSince":"2026-10-20","daysOnDose":41,"weightDeltaKg":-0.2,"readingsCount":8,"medicationId":"tru"},"windowDays":21}"""
        path.endsWith("/phase-config") -> """{"greenValue":60,"greenMode":"MINUTES","yellowValue":50,"yellowMode":"PERCENT","orangeValue":0,"orangeMode":"MINUTES","redValue":240,"redMode":"MINUTES"}"""
        path.endsWith("/side-effects") -> sideEffects
        path == "/api/medications/lis/efficacy" -> efficacy
        path == "/api/medications/tru/glp1" -> steps
        path == "/api/medications/tru/inventory" -> pens
        path == "/api/medications/tru/intake" -> injections
        path == "/api/medications/tru/courses" -> """{"canStartCourse":true,"courses":[{"id":"c1","startsOn":"2026-08-03","endsOn":null,"status":"CURRENT"}]}"""
        path == "/api/medications/tru/dose-history" -> """{"from":"2025-11-29T00:00:00Z","to":"2026-11-30T23:59:59Z","family":"weekly","hasExpectedSlots":true,"rows":[]}"""
        else -> null
    }

    private const val row = """"active":true,"createdAt":"2026-03-02T08:00:00Z","notificationsEnabled":true"""
    private const val trulicity = """{"id":"tru","name":"Trulicity","dose":"1,5 mg",$row,"category":"DIABETES","deliveryForm":"INJECTION","trackInjectionSites":true,"treatmentClass":"GLP1",
        "lastTakenAt":"2026-11-23T08:05:00Z","nextDueAt":"2026-11-30T09:00:00Z","schedules":[{"scheduleType":"SCHEDULED","rrule":"FREQ=WEEKLY;BYDAY=MO","timesOfDay":["10:00"],"windowStart":"10:00"}]}"""
    private const val vitamin = """{"id":"vit","name":"Vitamin D3","dose":"1 Tablette",$row,"category":"VITAMIN","schedules":[{"scheduleType":"SCHEDULED","rrule":"FREQ=DAILY","timesOfDay":["09:00"],"windowStart":"09:00"}],
        "ingredients":[{"nutrient":"vitamin_d","amountPerUnit":25,"unit":"ug","enteredAmount":1000,"enteredUnit":"IU","label":"Vitamin D"},{"nutrient":"magnesium","amountPerUnit":100,"unit":"mg","label":"Magnesium"}]}"""
    private const val catalog = """{"entries":[
        {"code":"vitamin_d","unit":"ug","labelKey":"k","label":"Vitamin D","syncable":true,"inputUnits":[{"unit":"ug","factorToCanonical":1},{"unit":"IU","factorToCanonical":0.025}],"upperLimit":null},
        {"code":"magnesium","unit":"mg","labelKey":"k","label":"Magnesium","syncable":true,"inputUnits":[{"unit":"mg","factorToCanonical":1}],"upperLimit":null}]}"""
    private const val sideEffects = """{"items":[
        {"id":"s1","userId":"user-1","medicationId":"m","category":"GASTROINTESTINAL","entry":"NAUSEA","severity":3,"occurredAt":"2026-11-28T18:00:00Z","notes":"Nach dem Abendessen"},
        {"id":"s2","userId":"user-1","medicationId":"m","category":"GENERAL","entry":"FATIGUE","severity":1,"occurredAt":"2026-11-20T09:00:00Z"}],"meta":{"total":2},
        "taxonomy":{"groups":[{"key":"gi","label":"Magen und Darm","entries":[{"entry":"NAUSEA","label":"Übelkeit"},{"entry":"VOMITING","label":"Erbrechen"}]},
        {"key":"other","label":"Allgemein","entries":[{"entry":"FATIGUE","label":"Müdigkeit"},{"entry":"OTHER","label":"Anderes","noteRequired":true}]}],"noteMaxLength":280}}"""
    private const val steps = """{"doseChanges":[{"id":"d1","effectiveFrom":"2026-08-03T00:00:00Z","doseValue":0.75,"doseUnit":"mg"},{"id":"d2","effectiveFrom":"2026-10-20T00:00:00Z","doseValue":1.5,"doseUnit":"mg","note":"Erster Schritt"}],
        "recentIntakes":[{"takenAt":"2026-11-23T08:05:00Z","injectionSite":"ABDOMEN_LEFT"}],"inventory":{"pensRemaining":1,"dosesRemaining":3,"weeksOfSupply":3,"lowStock":false}}"""
    private const val pens = """{"items":[{"id":"pen-1","userId":"user-1","medicationId":"tru","state":"IN_USE","containerType":"PEN","manufacturer":"Hersteller A","doseStrength":"1,5 mg","purchasedAt":"2026-11-02T09:00:00Z","unitsTotal":4,"unitsRemaining":3,"printedExpiry":"2027-06-30T00:00:00Z","firstUseAt":"2026-11-23T08:05:00Z"}],
        "summary":{"unitsRemaining":3,"unitsTotal":4,"dosesRemaining":3,"dosesTotal":4,"expiredUnits":0},"meta":{"total":1}}"""

    private val injections = listOf("23" to "ABDOMEN_LEFT", "16" to "THIGH_RIGHT", "09" to "ABDOMEN_RIGHT", "02" to "THIGH_LEFT").joinToString(",", """{"events":[""", """],"meta":{"total":4,"limit":30,"offset":0}}""") { (day, site) ->
        """{"id":"i$day","scheduledFor":"2026-11-${day}T09:00:00Z","takenAt":"2026-11-${day}T08:05:00Z","skipped":false,"injectionSite":"$site"}"""
    }

    private val efficacy: String
        get() {
            val days = listOf("09-07" to 141, "09-14" to 139, "09-21" to 140, "09-28" to 138, "10-05" to 137, "10-12" to 134, "10-19" to 133, "10-26" to 131, "11-02" to 132, "11-09" to 130, "11-16" to 129, "11-23" to 128)
            val series = days.joinToString(",") { (day, value) -> """{"t":"2026-${day}T08:00:00Z","value":$value,"status":null}""" }
            val taken = days.drop(4).joinToString(",") { (day, _) -> """{"date":"2026-${day}T08:00:00Z","taken":7,"missed":0,"rate":1}""" }
            return """{"medicationId":"lis","medicationName":"Lisinopril","eligible":true,"reason":null,"startsOn":"2026-10-05T00:00:00Z","resolution":{"cls":"ACE_INHIBITOR","tier":"override"},"windowDays":90,"minWeeksPerSide":2,
                "markers":{"start":"2026-10-05T00:00:00Z","startSource":"startsOn","doseChanges":[],"pauses":[]},
                "targets":[{"kind":"metric","key":"BLOOD_PRESSURE","label":"Systolic blood pressure","unit":"mmHg","primary":true,"referenceBand":null,"levelShift":null,"series":[$series],
                "beforeAfter":{"present":true,"reason":null,"before":{"from":"2026-09-07T08:00:00Z","to":"2026-09-28T08:00:00Z","mean":139.5,"count":12},"after":{"from":"2026-10-05T08:00:00Z","to":"2026-11-23T08:00:00Z","mean":131.8,"count":16},"delta":{"mean":-7.7,"pct":-5.5}}}],
                "adherence":[$taken],"overrideOptions":{"metrics":[{"key":"WEIGHT","label":"Weight"}],"biomarkers":[]}}"""
        }
}
