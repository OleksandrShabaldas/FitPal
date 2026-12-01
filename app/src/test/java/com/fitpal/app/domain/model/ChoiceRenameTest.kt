package com.fitpal.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** The dish's name follows a "Not sure about" pick only when the old option is named in it (the 1 Dec review, #5). */
class ChoiceRenameTest {

    @Test
    fun swapsTheNamedPart() {
        assertEquals("Pork schnitzel with potatoes", renamedForChoice("Chicken schnitzel with potatoes", "Chicken schnitzel", "Pork schnitzel"))
    }

    @Test
    fun keepsLowercaseInsideTheName() {
        assertEquals("Potatoes with pork schnitzel", renamedForChoice("Potatoes with chicken schnitzel", "Chicken schnitzel", "Pork schnitzel"))
    }

    @Test
    fun leavesAnUnrelatedNameAlone() {
        assertEquals("Roast with gravy", renamedForChoice("Roast with gravy", "Pork loin", "Chicken breast"))
    }

    @Test
    fun matchesWholeWordsOnly() {
        assertEquals("Hamburger", renamedForChoice("Hamburger", "Ham", "Turkey"))
    }
}
