package cx.deco.android.features.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** composer.limits: the cases of web composer/drafts.ts `addFiles`/`submit` and model.ts `fileIssue`/`goesAsFile`. */
class ComposerLimitsTest {
    @Test fun aTextOver4000GoesAsAFile_countedAsPeopleReadIt() {
        assertFalse(ComposerLimits.goesAsFile("a".repeat(4000)))
        assertTrue(ComposerLimits.goesAsFile("a".repeat(4001)))
        // A mention link counts as its label (flatLength), so 3990 letters and one long link still fit.
        val link = "[@ana](https://chat.decocms.com/p/ana@example.com/with/a/long/path)"
        assertEquals(3990 + "@ana".length, ComposerLimits.flatLength("a".repeat(3990) + link))
        assertFalse(ComposerLimits.goesAsFile("a".repeat(3990) + link))
    }

    @Test fun files_atMostTenPerMessage_countingTheOnesStillUploading() {
        assertNull(ComposerLimits.attachIssue(attached = 9, uploading = 0))
        assertEquals(ChatNotice.TooManyFiles, ComposerLimits.attachIssue(attached = 9, uploading = 1))
        assertEquals(ChatNotice.TooManyFiles, ComposerLimits.attachIssue(attached = 10, uploading = 0))
    }

    @Test fun files_10MBOr50MBForAudio_andNotEmpty() {
        val mb = 1024L * 1024
        assertNull(ComposerLimits.fileNotice("a.png", 10 * mb, "image/png"))
        assertEquals(ChatNotice.TooBig("a.png"), ComposerLimits.fileNotice("a.png", 10 * mb + 1, "image/png"))
        assertNull(ComposerLimits.fileNotice("a.m4a", 50 * mb, "audio/mp4"))
        assertEquals(ChatNotice.TooBig("a.m4a"), ComposerLimits.fileNotice("a.m4a", 50 * mb + 1, "audio/mp4"))
        assertEquals(ChatNotice.FileEmpty("vazio.txt"), ComposerLimits.fileNotice("vazio.txt", 0, "text/plain"))
    }

    @Test fun send_waitsForUploads_thenRefusesAGoneReply_thenAnEleventhFile() {
        assertEquals(ChatNotice.AttachmentsPending, ComposerLimits.sendIssue(1, 7, replyVisible = false, files = 0, text = "oi"))
        assertEquals(ChatNotice.ReplyMissing, ComposerLimits.sendIssue(0, 7, replyVisible = false, files = 0, text = "oi"))
        assertNull(ComposerLimits.sendIssue(0, 7, replyVisible = true, files = 0, text = "oi"))
        assertNull(ComposerLimits.sendIssue(0, null, replyVisible = false, files = 10, text = "oi"))
        // The long text would be the 11th file.
        assertEquals(ChatNotice.TooManyFiles, ComposerLimits.sendIssue(0, null, replyVisible = false, files = 10, text = "a".repeat(4001)))
        assertNull(ComposerLimits.sendIssue(0, null, replyVisible = false, files = 9, text = "a".repeat(4001)))
    }
}
