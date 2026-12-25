package com.rockomnadzor.ioskeyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTest {
    @Test fun calculates() {
        assertEquals("100", Smart.calculate("итого 25*4="))
        assertEquals("14", Smart.calculate("2+3×4="))
        assertEquals("0.3", Smart.calculate("0,1+0,2="))
        assertEquals("-4", Smart.calculate("(1-3)*2="))
        assertNull(Smart.calculate("1/0="))
        assertNull(Smart.calculate("x="))
        assertNull(Smart.calculate("5="))
        assertNull(Smart.calculate("2+="))
    }

    @Test fun learns() {
        val words = UserWords()
        words.learn("привет", "Некит")
        assertTrue(!words.known("некит"))
        words.learn("привет", "некит")
        assertTrue(words.known("Некит"))
        assertEquals(listOf("некит"), UserWords(words.serialize()).next("Привет"))
        assertEquals(listOf("некит"), words.completions("нек"))
    }

    @Test fun parses() {
        assertEquals(mapOf("спс" to "спасибо"), Smart.replacements("Спс = спасибо\nмусор\n="))
        assertEquals("как", Smart.previousWord("ну как дел", "дел"))
        assertEquals("", Smart.previousWord("да. ", ""))
    }
}
