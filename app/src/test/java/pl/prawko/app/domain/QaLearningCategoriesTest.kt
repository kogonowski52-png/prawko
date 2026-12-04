package pl.prawko.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class QaLearningCategoriesTest {
    @Test
    fun keepsOnlyFiveMainCategoriesInDisplayOrderEvenWhenAllElevenAreActive() {
        val source = LicenseCategory.entries.reversed().mapIndexed { index, category -> CategorySummary(category.name, 50, index) }
        val expected = listOf("A", "B", "C", "D", "T").map { category -> source.single { it.category == category } }

        assertEquals(expected, source.availableQaCategories())
    }

    @Test
    fun excludesMissingOrEmptyCategoriesEvenWhenOtherCategoriesHaveQuestions() {
        val categoryB = CategorySummary("B", 2_128, 12)
        val source = listOf(CategorySummary("A1", 140, 0), categoryB, CategorySummary("D", 0, 0))

        assertEquals(listOf(categoryB), source.availableQaCategories())
        assertEquals(emptyList<CategorySummary>(), source.filterNot { it == categoryB }.availableQaCategories())
    }
}
