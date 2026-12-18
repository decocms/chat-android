package cx.deco.android.core.chat

const val CHAT_NAME = "chat"

private val chatChannelId = Regex("ch[0-9a-f]{20}")

/** The server's personal receive-only room (shared/dm.ts). It is independent of the DM flag. */
fun isChatChannelId(id: String): Boolean = chatChannelId.matches(id)
