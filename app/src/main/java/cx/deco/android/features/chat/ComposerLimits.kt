package cx.deco.android.features.chat

import cx.deco.android.features.files.RoomUploads

/**
 * composer.limits, the pure half (web features/composer/drafts.ts `addFiles`/`submit`, model.ts `fileIssue`/`goesAsFile`,
 * shared/composition.ts): what stops a send or an attachment, and what goes as a file. The words are web model.ts
 * `composerError` (ChatNotice → noticeText).
 */
object ComposerLimits {
    /** shared/composition.ts MESSAGE_TEXT_LIMIT: counted flat ([flatLength]). */
    const val MESSAGE_TEXT_LIMIT = 4000
    /** shared/composition.ts MESSAGE_FILE_LIMIT. */
    const val MESSAGE_FILE_LIMIT = 10
    /** web composer/model.ts LONG_MESSAGE_FILE (translated: "message.md" in English, R.string.chat_long_message_file). */
    const val LONG_MESSAGE_FILE = "mensagem.md"
    const val LONG_MESSAGE_TYPE = "text/markdown"

    private val MENTION_LINK = Regex("""\[(@[^\]\n]*)]\([^)\s]*\)""")

    /**
     * How long [text] is as people read it (shared/inline/flatten.ts `flatLength`): a mention link `[@ana](…)` counts as
     * its label. Time tokens are not flattened here (Android's composer does not write them).
     */
    fun flatLength(text: String): Int =
        if (!text.contains("[@")) text.length else MENTION_LINK.replace(text) { it.groupValues[1] }.length

    /** web model.ts `goesAsFile`: too long for a message, so it goes whole as [LONG_MESSAGE_FILE] with no text. */
    fun goesAsFile(text: String) = flatLength(text) > MESSAGE_TEXT_LIMIT

    enum class FileIssue { Size, Empty }

    /** web model.ts `fileIssue`: over 10 MB (50 MB for audio), or empty. */
    fun fileIssue(size: Long, type: String): FileIssue? = when {
        size > RoomUploads.maxBytes(type) -> FileIssue.Size
        size == 0L -> FileIssue.Empty
        else -> null
    }

    /** The notice for a file that can't be attached, or null. */
    fun fileNotice(name: String, size: Long, type: String): ChatNotice? = when (fileIssue(size, type)) {
        FileIssue.Size -> ChatNotice.TooBig(name)
        FileIssue.Empty -> ChatNotice.FileEmpty(name)
        null -> null
    }

    /** web drafts.ts `addFiles`: one more file would pass [MESSAGE_FILE_LIMIT] ("attachments-limit"). */
    fun attachIssue(attached: Int, uploading: Int): ChatNotice? =
        if (attached + uploading >= MESSAGE_FILE_LIMIT) ChatNotice.TooManyFiles else null

    /**
     * web drafts.ts `submit`, in its order: files still uploading ("attachments-pending"), a reply to a message that is
     * gone ("reply-missing"), and a long text that would be the 11th file ("attachments-limit"). Null: it may go.
     */
    fun sendIssue(uploading: Int, replyTo: Long?, replyVisible: Boolean, files: Int, text: String): ChatNotice? = when {
        uploading > 0 -> ChatNotice.AttachmentsPending
        replyTo != null && !replyVisible -> ChatNotice.ReplyMissing
        goesAsFile(text) && files >= MESSAGE_FILE_LIMIT -> ChatNotice.TooManyFiles
        else -> null
    }
}
