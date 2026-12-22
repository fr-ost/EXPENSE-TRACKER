package io.github.fr_ost.hisab.ui

import androidx.compose.ui.test.assertIsSelected
import io.github.fr_ost.hisab.core.Category
import io.github.fr_ost.hisab.core.CategoryKind
import io.github.fr_ost.hisab.core.EntryFilter
import io.github.fr_ost.hisab.core.ExpenseScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Categories: adding and changing them, and what happens to the ones that were used. */
class CategoriesTest : LedgerFormsTest() {
    private fun saved(name: String): Category = saved.categories.first { it.name == name }

    /** The names to choose from when something is added, in their order. */
    private fun offered(kind: CategoryKind = CategoryKind.EXPENSE): List<String> = book.categories.filter { it.kind == kind && !it.isArchived }.map { it.name }

    /** The starter categories, with Food used twice. */
    private val used = small.copy(transactions = listOf(spent("a", 100_00, daysAgo(2)), spent("b", 50_00, daysAgo(1))))

    @Test
    fun aNewCategoryIsSavedAsFilledIn() {
        more(small, "Categories")
        tap("New category")
        assertTrue(shows("New expense category"))
        type("Name", " Vitamins   and such ")
        press("All icons")
        type("Search: food, rent, school…", "medicine")
        tap("Pill")
        press("Orange")
        press("Family")
        recreate()
        find("Orange").assertIsSelected()
        tap("Add category")
        val made = saved("Vitamins and such")
        assertEquals(listOf(CategoryKind.EXPENSE, "pill", "orange", ExpenseScope.FAMILY, false), listOf(made.kind, made.icon, made.color, made.defaultScope, made.isArchived))
        // At the end of its kind, before anything else is moved.
        assertEquals("Vitamins and such", offered().last())
        reach("Vitamins and such")
        assertTrue(shows("Not used yet"))
    }

    @Test
    fun anIncomeCategoryIsForNobodyInParticular() {
        more(small, "Categories")
        tap("Income")
        tap("New category")
        assertTrue(shows("New income category"))
        assertFalse(shows("Usually spent for"))
        type("Name", "Rent from upstairs")
        tap("Add category")
        assertEquals(CategoryKind.INCOME, saved("Rent from upstairs").kind)
        assertNull(saved("Rent from upstairs").defaultScope)
        reach("Rent from upstairs")
    }

    @Test
    fun aNameIsNeededAndIsOnlyUsedOnce() {
        more(small, "Categories")
        tap("New category")
        tap("Add category")
        assertTrue(shows("Give the category a name."))
        type("Name", "food")
        assertFalse(shows("Give the category a name."))
        tap("Add category")
        assertTrue(shows("You already have a category called food."))
        assertEquals(categories.size, saved.categories.size)
        type("Name", "Food for guests")
        assertFalse(shows("You already have a category called food."))
        tap("Add category")
        assertEquals("Food for guests", saved("Food for guests").name)
    }

    @Test
    fun aUsedCategoryIsArchivedInsteadOfDeleted() {
        more(used, "Categories")
        reach("Food")
        assertTrue(shows("2 transactions"))
        tap("Food")
        tap("Delete category")
        assertTrue(shows("Food can't be deleted"))
        assertTrue(shows("It is used by 2 transactions.", exact = false))
        tap("Archive")
        assertTrue(saved("Food").isArchived)
        assertTrue(saved.transactions.all { it.categoryId == category("Food").id })
        assertTrue(shows("Food archived"))
        // Hidden when something is added, and folded away here.
        assertFalse("Food" in offered())
        quiet()
        reach("Archived (1)")
        assertFalse(shows("Food", exact = true))
        tap("Archived (1)")
        reach("Food")
        tap("Food")
        tap("Archived")
        tap("Save changes")
        assertFalse(saved("Food").isArchived)
        tap("Undo")
        assertTrue(saved("Food").isArchived)
    }

    @Test
    fun anUnusedCategoryIsDeletedAfterAskingAndComesBack() {
        more(used, "Categories")
        reach("Transport")
        tap("Transport")
        tap("Delete category")
        assertTrue(shows("Delete Transport?"))
        tap("Cancel")
        assertTrue(saved.categories.any { it.name == "Transport" })
        tap("Delete category")
        tap("Delete")
        assertFalse(saved.categories.any { it.name == "Transport" })
        tap("Undo")
        assertEquals(category("Transport").copy(updatedAt = 0, device = ""), saved("Transport").copy(updatedAt = 0, device = ""))
    }

    @Test
    fun aCategoryOpensWhatWasRecordedInIt() {
        host(used, Screen.Categories, Sheet.EditCategory(category("Food").id))
        press("Show its 2 transactions")
        assertTrue(nav.sheets.isEmpty())
        assertEquals(Screen.Activity(EntryFilter(categoryId = category("Food").id)), nav.place.screen)
    }

    @Test
    fun categoriesMoveInTheirOrder() {
        more(small, "Categories")
        val before = offered()
        tap("Reorder")
        tap("Move ${before[1]} up")
        assertEquals(listOf(before[1], before[0]) + before.drop(2), offered())
        // The income ones keep theirs.
        assertEquals(categories.filter { it.kind == CategoryKind.INCOME }.map { it.name }, offered(CategoryKind.INCOME))
        tap("Done")
        assertFalse(shows("Move ${before[0]} up"))
    }

    @Test
    fun aCategoryMadeForAnotherSheetIsHandedOver() {
        host(small, Screen.Categories, Sheet.NewCategory(CategoryKind.EXPENSE, resultKey = "asked"))
        type("Name", "Pharmacy")
        tap("Add category")
        assertEquals(saved("Pharmacy").id, nav.results["asked"])
        assertTrue(nav.sheets.isEmpty())
    }

    @Test
    fun aCategoryCanBeMadeWhileABalanceIsCorrected() {
        host(small, Screen.Account("cash"), Sheet.UpdateBalance("cash"))
        type("What it holds, ৳", "940")
        press("Unrecorded spending")
        press("Choose a category")
        tap("New category")
        type("Name", "Tips")
        press("Family")
        tap("Add category")
        // Back on the first sheet, with the new one chosen and its usual scope.
        assertTrue(shows("Tips"))
        press("Update balance ·", exact = false)
        val entry = saved.transactions.single()
        assertEquals(listOf(saved("Tips").id, ExpenseScope.FAMILY, 60_00L), listOf(entry.categoryId, entry.scope, entry.amount))
    }

    @Test
    fun aCategoryMadeInPlaceOfAnotherBringsItsOwnScope() {
        host(small, Screen.Account("cash"), Sheet.UpdateBalance("cash"))
        type("What it holds, ৳", "940")
        press("Unrecorded spending")
        press("Choose a category")
        tap("Food")
        press("Category", exact = false)
        tap("New category")
        type("Name", "Help for home")
        press("Family")
        tap("Add category")
        press("Update balance ·", exact = false)
        val entry = saved.transactions.single()
        assertEquals(listOf(saved("Help for home").id, ExpenseScope.FAMILY), listOf(entry.categoryId, entry.scope))
    }
}
