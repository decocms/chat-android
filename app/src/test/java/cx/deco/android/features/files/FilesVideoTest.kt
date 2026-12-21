package cx.deco.android.features.files

import org.junit.Assert.assertEquals
import org.junit.Test

/** files.inline-video: a video (mp4, mov, webm) plays in the viewer; AVIF is an image (web shared/composition.ts). */
class FilesVideoTest {
    @Test fun videoAndAvifHaveTheirView() {
        assertEquals(FilesModel.View.Video, FilesModel.view("video/mp4", "a.mp4"))
        assertEquals(FilesModel.View.Video, FilesModel.view("video/webm", "a.webm"))
        assertEquals(FilesModel.View.Video, FilesModel.view("video/quicktime", "a.mov"))
        assertEquals(FilesModel.View.Image, FilesModel.view("image/avif", "a.avif"))
        assertEquals(FilesModel.View.Download, FilesModel.view("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "a.xlsx"))
    }
}
