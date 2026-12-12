package cohere.nano

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeamsTest {

    @Test
    fun `a piece that ends on a word a sentence cannot end on is joined to the next`() {
        assertEquals("Please write down the things that I'm going to buy.",
            Seams.join(listOf("Please write down the things that.", "I'm going to buy.")))
        assertEquals("the beach house and New York trip.",
            Seams.join(listOf("the beach house and.", "New York trip.")))
        assertEquals("the colours of the YouTube logo.",
            Seams.join(listOf("the colours of the.", "YouTube logo.")))
    }

    @Test
    fun `a piece that starts with a word that carries a sentence on is joined`() {
        assertEquals("the bicycle I'm fixing on the weekend.",
            Seams.join(listOf("the bicycle I'm fixing.", "On the weekend.")))
        assertEquals("slowly and carefully through the whole forest.",
            Seams.join(listOf("slowly and carefully.", "Through the whole forest.")))
    }

    @Test
    fun `a real sentence end between pieces is left alone`() {
        assertEquals("The weather is nice today. I'm going for a long walk.",
            Seams.join(listOf("The weather is nice today.", "I'm going for a long walk.")))
        assertEquals("Is it raining? And the wind too.",
            Seams.join(listOf("Is it raining?", "And the wind too.")))
    }

    @Test
    fun `a pause written as an ellipsis at a seam flows on`() {
        assertEquals("For dinner we could make pasta or something.",
            Seams.join(listOf("For dinner we could make...", "Pasta or something.")))
        assertEquals("She has been writing about the ocean.",
            Seams.join(listOf("She has been writing about...", "The ocean.")))
        assertEquals("Well, so it's like a song with no words.",
            Seams.join(listOf("Well, so...", "It's like a song with no words.")))
    }

    @Test
    fun `a piece that starts in lower case carries the sentence on`() {
        assertEquals("Pasta or something else.", Seams.join(listOf("Pasta or something.", "else.")))
    }

    @Test
    fun `a stock phrase is silence only when it is the whole of a short hearing`() {
        assertTrue(Seams.isSilencePhrase("Thank you.", speechMs = 800))
        assertTrue(Seams.isSilencePhrase(" Yeah. ", speechMs = 400))
        assertFalse("long enough to be meant", Seams.isSilencePhrase("Thank you.", speechMs = 2_000))
        assertFalse("inside real speech", Seams.isSilencePhrase("Thank you for coming.", speechMs = 900))
    }

    @Test
    fun `blank pieces and stray spaces disappear`() {
        assertEquals("one two", Seams.join(listOf(" one ", "", "two")))
        assertEquals("", Seams.join(emptyList()))
    }

    @Test
    fun `sentence ends are full stops, questions and exclamations`() {
        assertTrue(Seams.endsSentence("Done."))
        assertTrue(Seams.endsSentence("Done? "))
        assertTrue(Seams.endsSentence("Done!"))
        assertFalse(Seams.endsSentence("and then"))
    }
}
