package com.venusta.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SharedPayerTest {
    @Test
    fun aJoinedMemberPaysByDefaultNotTheGroupOwner() {
        assertEquals("Sam", defaultSharedPayer(listOf("Robin", "Sam"), "Sam"))
    }

    @Test
    fun theFirstMemberPaysWhenTheUserIsNotInTheGroup() {
        assertEquals("Robin", defaultSharedPayer(listOf("Robin", "Sam"), "Alex"))
        assertEquals("Robin", defaultSharedPayer(listOf("Robin", "Sam"), null))
    }
}
