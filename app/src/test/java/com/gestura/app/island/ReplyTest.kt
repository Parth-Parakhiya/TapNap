package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Test

class ReplyTest {

    private val reply = 1 // Notification.Action.SEMANTIC_ACTION_REPLY
    private val markRead = 2

    @Test
    fun picksTheReplyActionThatTakesTyping() {
        val actions = listOf(ReplySpec(markRead, freeForm = false), ReplySpec(0, freeForm = true), ReplySpec(reply, freeForm = true))
        assertEquals(2, replyAction(actions, reply))
    }

    @Test
    fun anyTypedInputWhenNothingSaysReply() {
        assertEquals(1, replyAction(listOf(ReplySpec(markRead, false), ReplySpec(0, true)), reply))
    }

    @Test
    fun noneWithoutFreeFormInput() {
        assertEquals(null, replyAction(listOf(ReplySpec(reply, false), ReplySpec(0, false)), reply))
        assertEquals(null, replyAction(emptyList(), reply))
    }
}
