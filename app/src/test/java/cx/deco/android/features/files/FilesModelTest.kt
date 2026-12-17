package cx.deco.android.features.files

import cx.deco.android.core.chat.Attachment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilesModelTest {
    private fun f(id: String, name: String, type: String, ts: Double) = Attachment(id, name, type, 100.0, "gui@deco.cx", ts)

    private val files = listOf(
        f("f1", "briefing.pdf", "application/pdf", 10.0),
        f("f2", "apps/placar.html", "text/html", 20.0),
        f("f3", "design/icone.png", "image/png", 50.0),
        f("f4", "design/icone.png", "image/png", 30.0),
        f("f5", "notas.md", "text/plain", 40.0),
        f("f6", "notas.md", "text/plain", 45.0),
        f("f7", "design/old/v1.png", "image/png", 5.0),
    )

    @Test fun kindsFollowTheWeb() {
        assertEquals("img", FilesModel.kind("image/png", "a.png"))
        assertEquals("md", FilesModel.kind("text/plain", "README.MD"))
        assertEquals("md", FilesModel.kind("text/markdown", "x"))
        assertEquals("txt", FilesModel.kind("text/csv", "a.csv"))
        assertEquals("audio", FilesModel.kind("audio/mp4", "a.m4a"))
        assertEquals("other", FilesModel.kind("application/zip", "a.zip"))
        assertEquals(FilesModel.View.Csv, FilesModel.view("text/plain", "a.csv"))
        assertEquals(FilesModel.View.Download, FilesModel.view("image/svg+xml", "a.svg"))
        assertTrue(FilesModel.readsBeside(files[1]))
        assertFalse(FilesModel.readsBeside(files[0]))
    }

    @Test fun rootListsEachUploadAndFoldersWithCounts() {
        val listing = FilesModel.listing(files, "all", "")
        assertEquals(listOf("f6", "f5", "f1"), listing.rows.map { it.file.id })
        assertEquals(listOf("apps" to 1, "design" to 3), listing.folders)
        assertEquals(7, listing.counts["all"])
        assertEquals(3, listing.counts["img"])
        assertEquals(null, listing.counts["audio"])
    }

    @Test fun inAFolderSameNamesAreVersionsNewestFirst() {
        val listing = FilesModel.listing(files, "all", "design")
        val row = listing.rows.single()
        assertEquals("f3", row.file.id)
        assertEquals(listOf("f3", "f4"), row.versions.map { it.id })
        assertEquals(listOf("old" to 1), listing.folders)
        assertEquals("design/old", FilesModel.listing(files, "all", "design/old").dir)
    }

    @Test fun anEmptyTabOrGoneFolderFallsBack() {
        assertEquals("all", FilesModel.listing(files, "audio", "").kind)
        assertEquals("", FilesModel.listing(files, "pdf", "design").dir)
        assertEquals(listOf("f1"), FilesModel.listing(files, "pdf", "").rows.map { it.file.id })
    }

    @Test fun versionsAndImages() {
        assertEquals(listOf("f6", "f5"), FilesModel.versions(files, "notas.md").map { it.id })
        assertEquals(listOf("f3", "f4", "f7"), FilesModel.images(files).map { it.id })
        assertEquals("design", FilesModel.folderOf("design/icone.png"))
        assertEquals(null, FilesModel.folderOf("icone.png"))
        assertEquals("icone.png", FilesModel.baseName("design/icone.png"))
    }

    @Test fun csvHandlesQuotesAndSemicolons() {
        assertEquals(listOf(listOf("a", "b, c"), listOf("1", "say \"hi\"")), FilesModel.csv("a,\"b, c\"\n1,\"say \"\"hi\"\"\"\n"))
        assertEquals(listOf(listOf("x", "y")), FilesModel.csv("x;y"))
    }

    @Test fun uploadTypesFollowTheServer() {
        assertEquals("text/markdown", RoomUploads.typeFor("notas.md", "application/octet-stream"))
        assertEquals("image/png", RoomUploads.typeFor("x.bin", "image/png"))
        assertEquals("audio/mp4", RoomUploads.typeFor("voz.m4a", null))
        assertEquals(null, RoomUploads.typeFor("video.mp4", "video/mp4"))
        assertEquals(null, RoomUploads.typeFor("x.zip", "application/zip"))
        assertEquals(50L * 1024 * 1024, RoomUploads.maxBytes("audio/ogg"))
        assertEquals(10L * 1024 * 1024, RoomUploads.maxBytes("image/png"))
    }

    @Test fun markdownBlocks() {
        val blocks = MarkdownDoc.parse("# Título\n\ntexto **forte**\ncontinua\n\n- um\n  - dois\n1. três\n\n> citação\n\n```\ncode\n```\n---")
        assertEquals(
            listOf(
                MarkdownDoc.Block.Heading(1, "Título"),
                MarkdownDoc.Block.Paragraph("texto **forte** continua"),
                MarkdownDoc.Block.Item("•", "um", 0),
                MarkdownDoc.Block.Item("•", "dois", 1),
                MarkdownDoc.Block.Item("1.", "três", 0),
                MarkdownDoc.Block.Quote("citação"),
                MarkdownDoc.Block.Code("code"),
                MarkdownDoc.Block.Rule,
            ),
            blocks,
        )
    }

    @Test fun markdownInlineMarksAndLinks() {
        val text = MarkdownDoc.inline("a **b** *c* `d` [e](https://x.com) https://y.com", androidx.compose.ui.graphics.Color.Gray, androidx.compose.ui.graphics.Color.Blue)
        assertEquals("a b c d e https://y.com", text.text)
        assertEquals(2, text.getLinkAnnotations(0, text.length).size)
    }
}

class FilesPinTest {
    @Test fun aFileIsPinnedOnlyByAFilePinWithItsId() {
        val pins = listOf(
            cx.deco.android.core.chat.Pin("p1", kind = "link", ref = "f1"),
            cx.deco.android.core.chat.Pin("p2", kind = "file", ref = "f2"),
        )
        assertEquals("p2", FilesModel.pinOf(pins, "f2")?.id)
        org.junit.Assert.assertNull(FilesModel.pinOf(pins, "f1"))
    }
}
