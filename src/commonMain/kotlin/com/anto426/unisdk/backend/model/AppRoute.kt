package com.anto426.unisdk.backend.model

import kotlinx.serialization.Serializable

@Serializable
enum class AppRoute(
    val path: String,
    val section: AppSection,
) {
    ATTENDANCE("attendance", AppSection.DIDATTICA),
    AVERAGES("averages", AppSection.DIDATTICA),
    BY_COURSE("by-course", AppSection.DIDATTICA),
    CAREER("career", AppSection.DIDATTICA),
    COURSE_DETAILS("course-details", AppSection.DIDATTICA),
    CREDITS("credits", AppSection.DIDATTICA),
    EXAM_ROUNDS("exam-rounds", AppSection.DIDATTICA),
    EXAM_ROUNDS_SECTION("exam-rounds/section/:section", AppSection.DIDATTICA),
    EXAM_STATISTICS("exam-statistics", AppSection.DIDATTICA),
    PROFESSOR_DETAILS("professor-details", AppSection.DIDATTICA),
    PROFESSOR_EXAM_ROUND("professor-exam-round", AppSection.DIDATTICA),
    PROFESSOR_EXAM_ROUNDS("professor-exam-rounds", AppSection.DIDATTICA),
    REPORTS_SEARCH("reports-search", AppSection.DIDATTICA),
    SELECT_CAREER("select-career", AppSection.DIDATTICA),
    STATISTICS("statistics", AppSection.DIDATTICA),
    SUMMARY("summary", AppSection.DIDATTICA),
    SURVEY_COMPILATION("survey-compilation", AppSection.DIDATTICA),
    SURVEY_FIRST_QUESTION_PAGE("survey-first-question-page", AppSection.DIDATTICA),
    SURVEY_LIST("survey-list", AppSection.DIDATTICA),
    TEACHINGS("teachings", AppSection.DIDATTICA),
    THESIS("thesis", AppSection.DIDATTICA),
    THESIS_DETAILS("thesis-details", AppSection.DIDATTICA),
    TIMETABLE("timetable", AppSection.DIDATTICA),
    NEWS("news", AppSection.SERVIZI),
    NEWS_ITEM("news-item", AppSection.SERVIZI),
    ONLINE_SERVICES("online-services", AppSection.SERVIZI),
    CONTACT("contact", AppSection.SERVIZI),
    CONTACTS("contacts", AppSection.SERVIZI),
    REMINDER("reminder", AppSection.SERVIZI),
    TAXES("taxes", AppSection.SERVIZI),
    TRANSPORT("transport", AppSection.SERVIZI),
    TUTORIAL("tutorial", AppSection.SERVIZI),
    CONNECTED_DEVICES("connected-devices", AppSection.PROFILO),
    DETAILS("details", AppSection.PROFILO),
    DISCONNECT("disconnect", AppSection.PROFILO),
    LOCK("lock", AppSection.PROFILO),
    PREFERENCES("preferences", AppSection.PROFILO),
    PRIVACY("privacy", AppSection.PROFILO),
    USER_DETAILS("user-details", AppSection.PROFILO),
    ;

    val routeKey: String
        get() = name

    val displayName: String
        get() =
            path.replace("/:section", "")
                .replace("-", " ")
                .replace("/", " ")
                .split(" ")
                .filter { it.isNotBlank() }
                .joinToString(" ") { token ->
                    token.replaceFirstChar { first -> first.uppercaseChar() }
                }

    companion object {
        fun bySection(section: AppSection): List<AppRoute> =
            entries.filter { it.section == section }

        fun fromRouteKeyOrNull(raw: String?): AppRoute? {
            if (raw.isNullOrBlank()) {
                return null
            }
            return entries.firstOrNull { it.name == raw }
        }

        fun fromPathOrNull(raw: String?): AppRoute? {
            if (raw.isNullOrBlank()) {
                return null
            }
            return entries.firstOrNull { it.path == raw }
        }
    }
}
