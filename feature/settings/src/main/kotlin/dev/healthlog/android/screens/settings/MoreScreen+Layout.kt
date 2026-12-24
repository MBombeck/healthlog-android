package dev.healthlog.android.screens.settings

object MoreScreen {
    /** What the More tab lists: words, symbols and identifiers in one place. */
    object Layout {
        const val recordsSectionTitle = "Records & achievements"
        const val clinicalSectionTitle = "Health & care"
        const val navigationTitle = "More"
        const val gearToolbarAccessibilityLabel = "Open Settings"
        const val gearToolbarAccessibilityIdentifier = "more.toolbar.gear"
        const val shareToolbarAccessibilityLabel = "Share with your doctor"
        const val shareToolbarAccessibilityIdentifier = "more.toolbar.share"

        /** [title] and [subtitle] are keys of the catalogue. */
        data class Row(val id: String, val icon: String, val title: String, val subtitle: String? = null) {
            val accessibilityIdentifier: String
                get() = "more.row.$id"
        }

        val achievementsRow = Row("achievements", "trophy.fill", "Achievements", "Badges, milestones")
        val cycleRow = Row("cycle", "drop.fill", "Cycle", "Calendar, predictions, phases")
        val workoutsRow = Row("workouts", "figure.run", "Workouts", "Workouts from Apple Health")
        val timelineRow = Row("timeline", "calendar.day.timeline.left", "timeline.title", "timeline.more.subtitle")
        val measurementsRow = Row("measurements", "list.bullet.rectangle", "Measurements", "Every reading, newest first")
        val labsRow = Row("labs", "testtube.2", "labs.list.title", "more.labs.subtitle")
        val imagingRow = Row("imaging", "viewfinder", "imaging.title", "settings.modules.imaging.subtitle")
        val visitsRow = Row("visits", "calendar.badge.clock", "visits.title", "visits.more.subtitle")
        val vaccinationsRow = Row("vaccinations", "syringe", "vaccinations.title", "vaccinations.more.subtitle")
        val illnessRow = Row("illness", "heart.text.square", "illness.journal.title", "more.illness.subtitle")
        val seizuresRow = Row("seizures", "bolt.circle", "seizures.title", "seizures.more.subtitle")
        val visitsRow = Row("visits", "calendar.badge.clock", "visits.title", "visits.more.subtitle")
        val vaccinationsRow = Row("vaccinations", "syringe", "vaccinations.title", "vaccinations.more.subtitle")
        val documentsRow = Row("documents", "doc.text.magnifyingglass", "documents.list.title", "more.documents.subtitle")
        val nutritionRow = Row("nutrition", "leaf", "nutrients.list.title", "more.nutrients.subtitle")
        val environmentRow = Row("environment", "cloud.sun", "environment.list.title", "more.environment.subtitle")
        val aboutMeRow = Row("about_me", "person.text.rectangle", "aboutMe.title", "more.aboutMe.subtitle")
        val mentalWellbeingRow = Row("mental_wellbeing", "brain.head.profile", "more.mentalWellbeing.title", "more.mentalWellbeing.subtitle")
        val vorsorgeRow = Row("vorsorge", "stethoscope", "Preventive care", "Measurement reminders, check-ups")
        val medicalSourcesRow = Row("medical_sources", "text.book.closed", "more.medicalSources.title", "more.medicalSources.subtitle")

        // Shown by the account page.
        val signOutRow = Row("sign_out", "rectangle.portrait.and.arrow.right", "Sign out", "Your data on the server is preserved")
        val deleteAccountRow = Row("delete_account", "trash.fill", "Delete account", "more.deleteAccount.subtitle")

        val recordsRows: List<Row> = listOf(timelineRow, achievementsRow, workoutsRow, measurementsRow)
        val clinicalRows: List<Row> = listOf(
            aboutMeRow, vorsorgeRow, medicalSourcesRow, labsRow, imagingRow, visitsRow, illnessRow, seizuresRow, vaccinationsRow, documentsRow,
            mentalWellbeingRow, cycleRow,
        )
        val renderedRows: List<Row> = listOf(
            aboutMeRow, vorsorgeRow, medicalSourcesRow, labsRow, imagingRow, visitsRow, illnessRow, seizuresRow, vaccinationsRow, documentsRow,
            mentalWellbeingRow, cycleRow, nutritionRow, environmentRow, timelineRow, achievementsRow, workoutsRow, measurementsRow, signOutRow, deleteAccountRow,
        )
    }
}

// omitted: cycleSectionTitle: nothing reads it on iOS
// omitted: cycleSettingsRow, more_cyclesettings_title, t_turn_tracking_on_or_off_apple_health_syn_5306: the page of Apple Health, where iOS has the switch of the cycle; here it is a module of the account
// omitted: personalRecordsRow, t_personal_records_506e, t_best_values_streaks_milestones_bffa: the browser has no page for it, so the row comes with its screen
// omitted: allergiesRow, familyHistoryRow, allergies_list_title, more_allergies_subtitle, familyhistory_list_title: rows of the page "About me"
