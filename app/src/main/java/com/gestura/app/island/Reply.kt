package com.gestura.app.island

/** What matters about a notification action for replying: its meaning and whether it takes typing. */
data class ReplySpec(val semantic: Int, val freeForm: Boolean)

/**
 * The action a typed reply goes to: the one marked as a reply that takes free-form text, else
 * the first that takes free-form text; null when nothing takes typing.
 */
fun replyAction(actions: List<ReplySpec>, replySemantic: Int): Int? {
    val typed = actions.withIndex().filter { it.value.freeForm }
    return (typed.firstOrNull { it.value.semantic == replySemantic } ?: typed.firstOrNull())?.index
}
