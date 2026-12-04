package pl.prawko.app.domain

private val QaLearningCategories = listOf(LicenseCategory.A, LicenseCategory.B, LicenseCategory.C, LicenseCategory.D, LicenseCategory.T)

internal fun List<CategorySummary>.availableQaCategories(): List<CategorySummary> {
    val summaries = associateBy(CategorySummary::category)
    return QaLearningCategories.mapNotNull { summaries[it.name]?.takeIf { summary -> summary.questionCount > 0 } }
}
