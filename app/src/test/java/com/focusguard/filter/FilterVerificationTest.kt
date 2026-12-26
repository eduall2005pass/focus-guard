package com.focusguard.filter

import com.focusguard.filter.FocusInputFilter
import org.junit.Assert.*
import org.junit.Test

class FilterVerificationTest {

    @Test
    fun testExplicitHitsInEnglishAndLeet() {
        assertNotNull(FocusInputFilter.explicitHit("porn"))
        assertNotNull(FocusInputFilter.explicitHit("p0rn"))
        assertNotNull(FocusInputFilter.explicitHit("p o r n"))
        assertNotNull(FocusInputFilter.explicitHit("this is xxx content"))
        assertNotNull(FocusInputFilter.explicitHit("https://example.com/search?q=sexy+video"))
        assertNotNull(FocusInputFilter.explicitHit("chudacudi"))
        assertNotNull(FocusInputFilter.explicitHit("cuda cudi"))
    }

    @Test
    fun testExplicitHitsInBengali() {
        assertNotNull(FocusInputFilter.explicitHit("পর্ন"))
        assertNotNull(FocusInputFilter.explicitHit("পর্নোগ্রাফি"))
        assertNotNull(FocusInputFilter.explicitHit("চটি গল্প"))
        assertNotNull(FocusInputFilter.explicitHit("চুদাচুদি"))
        assertNotNull(FocusInputFilter.explicitHit("যৌন"))
    }

    @Test
    fun testSafeWordsNotBlocked() {
        assertNull(FocusInputFilter.explicitHit("x"))
        assertNull(FocusInputFilter.explicitHit("X"))
        assertNull(FocusInputFilter.explicitHit("xx"))
        assertNull(FocusInputFilter.explicitHit("box"))
        assertNull(FocusInputFilter.explicitHit("taxi"))
        assertNull(FocusInputFilter.explicitHit("pixel"))
        assertNull(FocusInputFilter.explicitHit("exercise"))
        assertNull(FocusInputFilter.explicitHit("extra"))
        assertNull(FocusInputFilter.explicitHit("imagine"))
        assertNull(FocusInputFilter.explicitHit("branding"))
        assertNull(FocusInputFilter.explicitHit("medical case discussion"))
        assertNull(FocusInputFilter.explicitHit("bhabishyat"))
    }

    @Test
    fun testNoInWordBlockingInEnglish() {
        // Scunthorpe problem prevention: internal substrings must never trigger a block
        assertNull(FocusInputFilter.explicitHit("antiviral"))
        assertNull(FocusInputFilter.explicitHit("antiviral therapy for hepatitis"))
        assertNull(FocusInputFilter.explicitHit("viral pneumonia"))
        assertNull(FocusInputFilter.explicitHit("viral load testing"))
        assertNull(FocusInputFilter.explicitHit("therapist"))
        assertNull(FocusInputFilter.explicitHit("physical therapist"))
        assertNull(FocusInputFilter.explicitHit("consultant"))
        assertNull(FocusInputFilter.explicitHit("document"))
        assertNull(FocusInputFilter.explicitHit("clinical documentation"))
        assertNull(FocusInputFilter.explicitHit("tetanus"))
        assertNull(FocusInputFilter.explicitHit("tetanus toxoid vaccine"))
        assertNull(FocusInputFilter.explicitHit("manuscript"))
        assertNull(FocusInputFilter.explicitHit("assessment"))
        assertNull(FocusInputFilter.explicitHit("clinical assessment"))
        assertNull(FocusInputFilter.explicitHit("Samsung Pass"))
        assertNull(FocusInputFilter.explicitHit("password manager"))
        assertNull(FocusInputFilter.explicitHit("appetite"))
        assertNull(FocusInputFilter.explicitHit("loss of appetite"))
        assertNull(FocusInputFilter.explicitHit("title"))
        assertNull(FocusInputFilter.explicitHit("case title"))
        assertNull(FocusInputFilter.explicitHit("bamboo"))
        assertNull(FocusInputFilter.explicitHit("compassion"))
        assertNull(FocusInputFilter.explicitHit("secular"))
    }

    @Test
    fun testNoInWordBlockingInBengali() {
        // Bengali legitimate words & medical expressions must never be blocked
        assertNull(FocusInputFilter.explicitHit("রোগীর জ্বর বাড়া"))
        assertNull(FocusInputFilter.explicitHit("ওজন বাড়া"))
        assertNull(FocusInputFilter.explicitHit("মায়ের দুধ শিশুর জন্য উত্তম"))
        assertNull(FocusInputFilter.explicitHit("গরুর খাঁটি দুধ"))
        assertNull(FocusInputFilter.explicitHit("প্রস্তাবনা"))
        assertNull(FocusInputFilter.explicitHit("মস্তক ও করোটি"))
        assertNull(FocusInputFilter.explicitHit("আমার ভাবি অসুস্থ"))
        assertNull(FocusInputFilter.explicitHit("পুংলিঙ্গ ও স্ত্রীলিঙ্গ"))
    }
}
