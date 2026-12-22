package io.github.fr_ost.hisab.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneMakerTest {
    private fun name(manufacturer: String, brand: String) = PhoneMaker.of(manufacturer, brand)?.name

    @Test
    fun makersAreKnownByBrandAndManufacturer() {
        assertEquals("Xiaomi", name("Xiaomi", "Redmi"))
        assertEquals("Xiaomi", name("Xiaomi", "POCO"))
        // Realme and OnePlus phones may name Oppo as their manufacturer: the brand is what stands on the phone.
        assertEquals("Realme", name("OPPO", "realme"))
        assertEquals("OnePlus", name("OPPO", "OnePlus"))
        assertEquals("Vivo", name("vivo", "iQOO"))
        assertEquals("Samsung", name("samsung", "samsung"))
        assertEquals("Tecno", name("TECNO MOBILE LIMITED", "TECNO"))
        assertEquals("Infinix", name("INFINIX MOBILITY LIMITED", "Infinix"))
        assertEquals("itel", name("ITEL MOBILE LIMITED", "itel"))
        assertEquals("Huawei", name("HUAWEI", "HUAWEI"))
        assertEquals("Honor", name("HUAWEI", "HONOR"))
    }

    @Test
    fun phonesThatLetAppsBeAreLeftInPeace() {
        for ((manufacturer, brand) in listOf("Google" to "google", "motorola" to "motorola", "HMD Global" to "Nokia", "Sony" to "Sony", "unknown" to "Android")) {
            assertNull(manufacturer, PhoneMaker.of(manufacturer, brand))
        }
    }

    @Test
    fun everyMakerHasStepsToFollow() {
        for (brand in listOf("xiaomi", "oppo", "realme", "oneplus", "vivo", "samsung", "huawei", "honor", "tecno", "infinix", "itel", "asus")) {
            val maker = PhoneMaker.of(brand, brand)!!
            assertEquals(brand, 2, maker.steps.size)
        }
        assertEquals(2, PhoneMaker.other.steps.size)
    }
}
