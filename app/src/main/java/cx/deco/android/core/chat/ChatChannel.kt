package cx.deco.android.core.chat

const val CHAT_NAME = "chat"

private val chatChannelId = Regex("ch[0-9a-f]{20}")

/** The server's personal receive-only room (shared/dm.ts). It is independent of the DM flag. */
fun isChatChannelId(id: String): Boolean = chatChannelId.matches(id)

private val smartInboxRoomId = Regex("si[0-9a-f]{20}")

/**
 * chat's own conversation in your lists: the legacy channel, or your Inbox, which `/api/me` lists as a DM with chat
 * once it has a line (decocms/chat #1460: chat's notices are written in the Inbox; the channels are gone). Drawn with
 * chat's mark and never a destination (web shared/dm.ts isOwnerOnlyId).
 */
fun isOfficialChatId(id: String): Boolean = chatChannelId.matches(id) || smartInboxRoomId.matches(id)
