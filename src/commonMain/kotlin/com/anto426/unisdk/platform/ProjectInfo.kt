package com.anto426.unisdk.platform

import io.ktor.http.URLBuilder
import io.ktor.http.takeFrom

/** Public project coordinates shared by credits, support, and legal pages. */
object ProjectInfo {
    const val authorLogin = "Anto426"
    const val repository = "Anto426-Project/uniapp"
    const val authorUrl = "https://github.com/$authorLogin"
    const val repositoryUrl = "https://github.com/$repository"
    const val issuesUrl = "$repositoryUrl/issues"
    const val privacyPolicyUrl = "https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement"

    /** Creates a browser draft; publication is performed by the user on GitHub. */
    fun bugReportUrl(info: AppInfo = AppInfoProvider.current): String {
        val body = buildString {
            appendLine("## Problema")
            appendLine("Descrivi il problema senza inserire credenziali o dati personali.")
            appendLine("\n## Passaggi per riprodurlo\n1. ")
            appendLine("\n## Comportamento atteso\n")
            appendLine("## Versioni")
            appendLine("- UniApp: ${info.versionName} (${info.versionCode ?: "unknown"})")
            appendLine("- Piattaforma: ${info.platform}; ${info.osVersion}")
            appendLine("- Build: ${info.buildType}; ${info.sourceRevision.take(12)}")
            info.modules.forEach { module ->
                appendLine("- ${module.name}: ${module.version} (${module.revision.take(12)}${if (module.hasLocalChanges) "; local changes" else ""})")
            }
            appendLine("\nLa segnalazione è pubblica. Rivedi il testo e gli eventuali allegati prima di pubblicare.")
        }
        return URLBuilder().apply {
            takeFrom("$issuesUrl/new")
            parameters.append("title", "[Bug]: ")
            parameters.append("body", body)
        }.buildString()
    }
}
