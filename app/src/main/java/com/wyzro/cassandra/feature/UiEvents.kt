package com.wyzro.cassandra.feature

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * One-shot UI message. Resource payloads are resolved by the UI in the
 * current locale; [Text] is only for already-localized or dynamic text
 * (for example a validation error produced by the argument checker).
 */
sealed interface UiMessage {
    data class Resource(
        @StringRes val resId: Int,
        val args: List<Any> = emptyList(),
    ) : UiMessage

    data class Plural(
        @PluralsRes val resId: Int,
        val quantity: Int,
        val args: List<Any> = emptyList(),
    ) : UiMessage

    data class Text(val text: String) : UiMessage
}

/**
 * Buffered one-shot event stream. Unlike a StateFlow, identical consecutive
 * events are each delivered once and never conflated or replayed.
 */
class OneShotEvents<T>(capacity: Int = Channel.BUFFERED) {
    private val channel = Channel<T>(capacity)

    val flow: Flow<T> = channel.receiveAsFlow()

    fun emit(event: T) {
        channel.trySend(event)
    }
}

/** Where feature controllers report one-shot user messages. */
interface MessageSink {
    fun show(message: String)
    fun showRes(@StringRes resId: Int, vararg args: Any)
    fun showPlural(@PluralsRes resId: Int, quantity: Int, vararg args: Any)
}
