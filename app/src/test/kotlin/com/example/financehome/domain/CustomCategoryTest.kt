package com.example.financehome.domain

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.financehome.data.repository.CustomCategoryRepository
import com.example.financehome.ui.transactions.PREDEFINED_CATEGORIES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CustomCategoryTest {

    @Test
    fun mergeCategoryNames_keepsPredefinedAddsCustomAndDeduplicatesCaseInsensitively() {
        val merged = CategoryCatalog.mergeCategoryNames(
            predefined = listOf("Food & Dining", "Groceries"),
            customCategories = listOf(
                CustomCategory("Pets", "🐾"),
                CustomCategory("groceries", "🛒"), // duplicate ignoring case
                CustomCategory("Side Hustle", "💼")
            ),
            extraNames = listOf("  Pets ", "Home Gym")
        )
        assertEquals(listOf("Food & Dining", "Groceries", "Pets", "Side Hustle", "Home Gym"), merged)
    }

    @Test
    fun customCategoryRepository_persistsAddsUpdatesAndDeletes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = CustomCategoryRepository(context)
        repo.resetToDefaults()
        assertTrue(repo.customCategories.value.isEmpty())

        assertNull(repo.addCategory("   "))
        val pets = repo.addCategory("  Pets ", "🐾", defaultIsDiscretionary = false)
        assertNotNull(pets)
        assertEquals("Pets", pets!!.name)
        assertEquals("🐾", pets.icon)
        assertFalse(pets.defaultIsDiscretionary)

        // Updating existing custom category (case-insensitive) updates metadata without duplicating.
        repo.addCategory("pets", "🐶", defaultIsDiscretionary = true)
        assertEquals(1, repo.customCategories.value.size)
        assertEquals("🐶", repo.customCategories.value.first().icon)
        assertTrue(repo.customCategories.value.first().defaultIsDiscretionary)

        // Re-instantiate repository to prove SharedPreferences persistence works across launches.
        val reloaded = CustomCategoryRepository(context)
        assertEquals(1, reloaded.customCategories.value.size)
        assertEquals("Pets", reloaded.customCategories.value.first().name)

        // Merging with PREDEFINED_CATEGORIES exposes the custom category cleanly.
        val allNames = CategoryCatalog.mergeCategoryNames(PREDEFINED_CATEGORIES, reloaded.customCategories.value)
        assertTrue(allNames.contains("Pets"))

        reloaded.deleteCategory("PETS")
        assertTrue(reloaded.customCategories.value.isEmpty())
    }
}
