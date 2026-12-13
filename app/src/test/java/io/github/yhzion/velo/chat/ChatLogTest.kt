package io.github.yhzion.velo.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLogTest {
    private fun ChatLogBuilder.all(vararg lines: String) = apply { lines.forEach(::accept) }

    private val begun = arrayOf(
        """{"t":"open","agent":"claude","session":"s1"}""", """{"t":"user","u":"1","x":"Hi","img":0}""",
        """{"t":"tool","u":"a","n":"Bash","i":{"command":"ls"}}""", """{"t":"tool","u":"b","n":"Read","i":{"file_path":"/x/y.kt"}}""",
        """{"t":"result","u":"b","x":"text","e":0}""", """{"t":"result","u":"a","x":"no","e":1}""", """{"t":"text","u":"2","x":"**Done**"}""",
    )

    @Test fun aConversationComesWhole() {
        val b = ChatLogBuilder().all(*begun)
        assertNull("nothing before it is whole", b.take())
        val log = b.all("""{"t":"ready"}""").take()!!
        assertEquals("s1", log.session)
        assertEquals(3, log.items.size)
        assertEquals("Hi", (log.items[0] as UserMessage).text)
        val calls = (log.items[1] as ToolRun).calls
        assertEquals(listOf("no" to true, "text" to false), calls.map { it.result to it.failed })
        assertEquals(1, (log.items[2] as AgentReply).blocks.size)
        assertNull("nothing new", b.take())
    }

    @Test fun whatFollowsKeepsTheEntriesBefore() {
        val b = ChatLogBuilder().all(*begun, """{"t":"ready"}""")
        val first = b.take()!!
        val next = b.all("""{"t":"tool","u":"c","n":"Bash","i":{}}""").take()!!
        assertEquals(first.items, next.items.dropLast(1))
        val id = next.items.last().id
        val done = b.all("""{"t":"result","u":"c","x":"ok"}""").take()!!
        assertEquals(id, done.items.last().id)
        assertEquals("ok", (done.items.last() as ToolRun).calls.single().result)
    }

    @Test fun anotherConversationTakesThePlaceOfTheLast() {
        val b = ChatLogBuilder().all(*begun, """{"t":"ready"}""")
        b.take()
        b.all("""{"t":"open","session":"s2"}""", """{"t":"cut"}""", """{"t":"user","u":"1","x":"New"}""")
        assertNull("the old one stays until the new one is whole", b.take())
        val log = b.all("""{"t":"ready"}""").take()!!
        assertEquals("s2", log.session)
        assertTrue(log.cut)
        assertEquals("New", (log.items.single() as UserMessage).text)
        assertEquals(ChatMissing.NotStarted, b.all("""{"t":"none","why":"wait"}""").take()!!.missing)
    }

    @Test fun theSameConversationHasTheSameIdsEachTime() {
        val twice = List(2) { ChatLogBuilder().all(*begun, begun.last(), """{"t":"ready"}""").take()!!.items.map { it.id } }
        assertEquals(twice[0], twice[1])
        assertEquals("no id stands twice", twice[0].size, twice[0].toSet().size)
    }

    @Test fun aMessageTakenBackGoesWithAllAfterIt() {
        val b = ChatLogBuilder().all(*begun, """{"t":"user","u":"3","x":"Wrong"}""", """{"t":"tool","u":"c","n":"Bash","i":{}}""", """{"t":"ready"}""")
        b.take()
        val log = b.all("""{"t":"back","u":"3"}""", """{"t":"user","u":"4","x":"Right"}""", """{"t":"result","u":"c","x":"late"}""").take()!!
        assertEquals(listOf("Hi", "Right"), log.items.filterIsInstance<UserMessage>().map { it.text })
        assertEquals(4, log.items.size)
    }

    @Test fun brokenLinesAreLeftOut() {
        val b = ChatLogBuilder().all("""{"t":"open"}""", "bash: no job control", "{", """{"t":"result","u":"gone","x":""}""", """{"t":"new kind"}""", """{"t":"ready"}""")
        assertTrue(b.take()!!.items.isEmpty())
    }
}
