package com.rockomnadzor.ioskeyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class CorrectorTest {
    private fun load(name: String, abc: String) =
        Corrector(File("src/main/assets/$name.txt").readLines().asSequence(), abc)

    private val en = load("en", "abcdefghijklmnopqrstuvwxyz'")
    private val ru = load("ru", "абвгдежзийклмнопрстуфхцчшщъыьэюяё")

    @Test fun fixesTypos() {
        assertEquals("I'm", en.correction("im"))
        assertEquals("Hello", en.correction("Helllo"))
        assertEquals("привет", ru.correction("превет"))
    }

    @Test fun keepsGoodWords() {
        assertNull(en.correction("hello"))
        assertNull(ru.correction("привет"))
    }

    @Test fun completes() {
        assertEquals(3, en.completions("th").size)
    }
}
