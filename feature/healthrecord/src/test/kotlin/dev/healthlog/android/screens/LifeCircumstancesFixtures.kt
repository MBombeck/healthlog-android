package dev.healthlog.android.screens

import dev.healthlog.android.models.lifecircumstances.LifeCircumstances
import dev.healthlog.android.util.hlJson

/** The answers of `GET /api/anamnesis/life-circumstances` from `LifeCircumstancesFixtures` in the iOS tests. Invented values only. */
object LifeCircumstancesFixtures {
    private const val date = "2026-03-01T12:00:00.000Z"
    const val tobaccoValue = """{"schema":1,"products":["cigarettes"],"cigarettesPerDay":10,"startYear":1998,"quitMonth":"2019-03","secondhandSmoke":null}"""
    const val activityValue = """{"schema":1,"moderateDaysPerWeek":3,"moderateMinutesPerDay":40,"sittingHoursWorkday":7.5}"""
    const val workValue = """{"schema":1,"situation":"indoor","physicalNature":"mostly_sitting","nightWork":true,"exposures":["noise"]}"""
    const val freeValue = """{"schema":1,"days":[7,6]}"""
    private const val habitsValue =
        """{"schema":1,"napRegularly":false,"snoringReported":null,"dietPattern":"mixed","dietSpecifics":["low_carb"],"lateMealsPerWeek":2,"fruitVegPortionsPerDay":4,"caffeineDrinksPerDay":3,"latestCaffeine":"12_15"}"""
    const val goalsValue = """{"schema":1,"goals":["sleep","fitness"]}"""

    fun fact(id: String, kind: String, value: String, unreadable: Boolean = false) =
        """{"id":"$id","kind":"$kind","value":$value,"unreadable":$unreadable,"validFrom":"$date","validUntil":null,"provenance":"USER_REPORTED","createdAt":"$date"}"""

    fun section(key: String, ai: String, facts: List<String>, aiIncluded: Boolean = true, reviewDue: Boolean = false, confirmed: String? = date) =
        """{"key":"$key","aiSection":"$ai","aiIncluded":$aiIncluded,"lastConfirmedAt":${confirmed?.let { "\"$it\"" }},"reviewDue":$reviewDue,"facts":[${facts.joinToString(",")}]}"""

    private const val derived = """{"packYears":{"value":10.5,"status":"computed"},
        "activityMinutesPerWeek":{"value":120,"meetsWho150":false,"measuredStepsAvailable":true},
        "freeWeekdays":{"days":[6,7],"source":"fact"},
        "screeningHints":[
          {"id":"lung_ldct","status":"not_eligible","reasonKeys":["pack_years_below_15","a_reason_from_tomorrow"],"region":"DE",
           "sourceLabel":"G-BA, Beschluss vom 18.06.2025 (Deutschland)","sourceUrl":"https://www.g-ba.de/presse/pressemitteilungen-meldungen/1263/"},
          {"id":"colonoscopy_from_tomorrow","status":"suggested","reasonKeys":[],"region":"DE","sourceLabel":"x","sourceUrl":"https://x.invalid"}]}"""

    /** Nothing on file, and an instrument this version cannot show: it has no items. */
    private const val emptyAuditC =
        """{"latest":null,"history":[],"offerDue":true,"instrument":{"items":[],"locale":"de","validatedLocale":true,"standardDrink":"","attribution":""}}"""

    /** @param auditC null leaves the block out, as a server before v1.43 would */
    fun payload(sections: List<String>, derived: String = this.derived, extra: String = """{"SHIFT_SCHEDULE":false}""", auditC: String? = emptyAuditC) =
        """{"sections":[${sections.joinToString(",")}],"extraAiSections":$extra,"derived":$derived,${auditC?.let { "\"auditC\":$it," } ?: ""}"takeOver":[]}"""

    /** The six sections of someone who has answered nothing. */
    val unanswered: List<String> = listOf(
        "tobacco" to "SMOKING_STATUS", "alcohol" to "ALCOHOL_PATTERN", "activity" to "ACTIVITY", "work" to "WORK", "habits" to "HABITS", "goals" to "GOALS",
    ).map { (key, ai) -> section(key, ai, facts = emptyList(), confirmed = null) }

    /** Every kind answered, plus one kind and one section from a newer server. */
    fun full(auditC: String? = emptyAuditC): String = payload(
        listOf(
            section("tobacco", "SMOKING_STATUS", listOf(fact("f-smoke", "SMOKING_STATUS", "\"FORMER\""), fact("f-tob", "TOBACCO_DETAIL", tobaccoValue), fact("f-new", "SOMETHING_NEW", """{"schema":1}"""))),
            section("alcohol", "ALCOHOL_PATTERN", emptyList(), aiIncluded = false, confirmed = null),
            section("activity", "ACTIVITY", listOf(fact("f-act", "ACTIVITY_HABIT", activityValue)), reviewDue = true),
            section("work", "WORK", listOf(fact("f-shift", "SHIFT_SCHEDULE", "\"ROTATING\""), fact("f-work", "WORK_CONTEXT", workValue), fact("f-free", "FREE_WEEKDAYS", freeValue))),
            section("habits", "HABITS", listOf(fact("f-hab", "HABITS", habitsValue))),
            section("goals", "GOALS", listOf(fact("f-goal", "HEALTH_GOALS", goalsValue))),
            section("finances", "FINANCES", emptyList()),
        ),
        auditC = auditC,
    )

    fun decode(json: String): LifeCircumstances = hlJson.decodeFromString(LifeCircumstances.serializer(), json)
}
