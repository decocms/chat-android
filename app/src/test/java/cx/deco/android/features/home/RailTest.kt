package cx.deco.android.features.home

import cx.deco.android.core.chat.Book
import cx.deco.android.core.chat.ChatJson
import cx.deco.android.core.chat.Me
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** navigation.reorder / folders: the rail as the desktop draws it, and what each move makes of it. */
class RailTest {
    private fun item(room: String) = Rail.Item(null, listOf(room))
    private fun folder(id: String, vararg rooms: String) = Rail.Item(id, rooms.toList())

    private val me = Me(
        email = "dex@x",
        books = listOf(
            Book(id = "c", position = 3.0, railFolder = "fx"),
            Book(id = "a", position = 0.0),
            Book(id = "d", position = 4.0, railFolder = "fx"),
            Book(id = "dm", dm = true, position = 1.0),
            Book(id = "new"),
            Book(id = "lost", position = 5.0, railFolder = "fgone"),
        ),
        folders = listOf(Me.Folder("fx", "Clientes", position = 2.0)),
    )

    @Test fun roomsAndFoldersByPositionWithoutDmsAndAGoneFolderFreesItsRooms() {
        val shape = Rail.shape(Rail.entries(me))
        assertEquals(listOf(item("a"), folder("fx", "c", "d"), item("lost"), item("new")), shape)
    }

    @Test fun aNewFolderTakesTheRoomsPlaceOrComesRightAfterTheOneItLeft() {
        val shape = listOf(item("a"), folder("fx", "c", "d"), item("e"))
        assertEquals(listOf(folder("fn", "a"), folder("fx", "c", "d"), item("e")), Rail.newFolder(shape, "a", "fn"))
        val dissolved = Rail.newFolder(shape, "c", "fn")
        assertEquals(listOf(item("a"), item("d"), folder("fn", "c"), item("e")), dissolved)
    }

    @Test fun intoAFolderOutOfItAndStepsAmongSiblings() {
        val shape = listOf(item("a"), folder("fx", "c", "d"), item("e"))
        assertEquals(listOf(item("a"), folder("fx", "c", "d", "e")), Rail.moveToFolder(shape, "e", "fx"))
        assertEquals(listOf(item("a"), item("d"), item("c"), item("e")), Rail.takeOut(shape, "c"))
        assertEquals(listOf(item("a"), folder("fx", "d", "c"), item("e")), Rail.step(shape, "c", 1))
        assertEquals(listOf(folder("fx", "c", "d"), item("a"), item("e")), Rail.step(shape, "fx", -1))
        assertFalse(Rail.canStep(shape, "d", 1))
        assertTrue(Rail.canStep(shape, "e", -1))
        assertEquals(listOf(item("e"), item("a"), folder("fx", "c", "d")), Rail.place(shape, "e", 0))
    }

    @Test fun deletingAFolderPutsItsRoomsInItsPlaceInOrderAndUndoRegroupsThem() {
        val shape = listOf(item("a"), folder("fx", "c", "d", "e"), item("b"))
        val dissolved = Rail.dissolve(shape, "fx")
        assertEquals(listOf(item("a"), item("c"), item("d"), item("e"), item("b")), dissolved)
        assertEquals(shape, Rail.regroup(dissolved, "fx", listOf("c", "d", "e")))
        // A room moved meanwhile stays where it went; the rest go back, where the first of them stands.
        val moved = listOf(item("a"), item("d"), item("b"), folder("fy", "c", "z"), item("e"))
        assertEquals(listOf(item("a"), folder("fx", "d", "e"), item("b"), folder("fy", "c", "z")), Rail.regroup(moved, "fx", listOf("c", "d", "e")))
        // Nothing left alone, or the folder is back already: nothing changes.
        assertEquals(shape, Rail.regroup(shape, "fx", listOf("c", "d", "e")))
    }

    @Test fun aFolderNameIsOneLineOfAtMost40AndBlankIsNone() {
        assertEquals("Clientes novos", Rail.folderName("  Clientes\n  novos "))
        assertEquals("a".repeat(40), Rail.folderName("a".repeat(60)))
        assertEquals("Q1 a", Rail.folderName("<Q1> \"a\""))
        assertEquals(null, Rail.folderName("   "))
        assertEquals(null, Rail.folderName(null))
    }

    @Test fun aNewFolderTakesTheFirstColourNoFolderHasThenGoesRound() {
        assertEquals("blue", Rail.nextTint(emptyList()))
        assertEquals("yellow", Rail.nextTint(listOf(Me.Folder("f1", tint = "blue"), Me.Folder("f2", tint = "green"), Me.Folder("f3"))))
        val all = cx.deco.android.core.ui.Tint.entries.mapIndexed { i, t -> Me.Folder("f$i", tint = t.id) }
        assertEquals("blue", Rail.nextTint(all))
        assertEquals("green", Rail.nextTint(all + Me.Folder("f9", tint = "blue")))
    }

    @Test fun theNewRailIsDrawnAtOnce() {
        val shape = listOf(folder("fn", "new"), item("a"), folder("fx", "c", "d"), item("lost"))
        val next = Rail.applied(me, shape)
        assertEquals(shape, Rail.shape(Rail.entries(next)))
        assertEquals(setOf("fn", "fx"), next.folders.map { it.id }.toSet())
        assertEquals("Clientes", next.folders.first { it.id == "fx" }.name)
    }

    @Test fun aClosedFolderSumsItsRoomsMarks() {
        val rooms = listOf(
            Book(id = "c", lastHumanId = 4, readId = 1),
            Book(id = "d", lastAgentId = 9, readId = 1, inCall = """["Ana"]"""),
        )
        val waits = me.copy(waits = listOf(Me.Wait("c", ref = "m1"), Me.Wait("x", ref = "m2")))
        val signals = Rail.signals(waits, rooms)
        assertEquals(1, signals.waits)
        assertEquals(Book.Unread.Human(3), signals.unread)
        assertTrue(signals.call)
        assertEquals(listOf("Ana"), rooms[1].callNames)
        assertEquals(emptyList<String>(), Book(id = "z", inCall = "nope").callNames)
    }

    @Test fun folderIdsHaveTheServersForm() {
        assertTrue(Regex("^f[a-z0-9]{6,23}$").matches(Rail.newFolderId(Random(1))))
    }

    @Test fun railFieldsComeFromMe() {
        val decoded = ChatJson.decodeFromString<Me>(
            """{"email":"x","books":[{"id":"a","position":2,"rail_folder":"fq","in_call":"[\"Ana\"]"}],"folders":[{"id":"fq","name":null,"tint":"blue","position":1}]}""",
        )
        assertEquals("fq", decoded.books.single().railFolder)
        assertEquals(listOf("Ana"), decoded.books.single().callNames)
        assertEquals("blue", decoded.folders.single().tint)
    }

    // navigation.rail: the phone rail's marks.

    @Test fun theEdgePillIsTheOpenRoomsBarElseADotForNews() {
        assertEquals(Rail.Pill.Selected, Rail.pill(Book(id = "a", lastHumanId = 5, readId = 1), selected = true))
        assertEquals(Rail.Pill.Human, Rail.pill(Book(id = "a", lastHumanId = 5, readId = 1), selected = false))
        assertEquals(Rail.Pill.Agent, Rail.pill(Book(id = "a", lastAgentId = 5, readId = 1), selected = false))
        assertEquals(Rail.Pill.Idle, Rail.pill(Book(id = "a", lastHumanId = 1, readId = 1), selected = false))
    }

    @Test fun freshDmsAreTheUnreadOnesNewestFirstButNotTheOpenOneNorYourOwn() {
        val me = Me(
            email = "dex@x",
            dm = "self",
            books = listOf(
                Book(id = "ana", dm = true, lastHumanId = 9, readId = 6, updatedAt = 10.0),
                Book(id = "bia", dm = true, lastAgentId = 3, readId = 1, updatedAt = 30.0),
                Book(id = "caio", dm = true, lastHumanId = 2, readId = 2, updatedAt = 40.0),
                Book(id = "self", dm = true, lastHumanId = 4, readId = 1, updatedAt = 50.0),
                Book(id = "room", lastHumanId = 4, readId = 1, updatedAt = 60.0),
            ),
        )
        assertEquals(listOf("bia" to 1L, "ana" to 3L), Rail.freshDms(me, current = null).map { it.book.id to it.count })
        assertEquals(listOf("bia"), Rail.freshDms(me, current = "ana").map { it.book.id })
    }

    @Test fun theCubeKnowsWhenAnAgentWorksAndWhenToStop() {
        val me = Me(email = "dex@x", books = listOf(Book(id = "a", busyUntil = 2_000.0), Book(id = "b", busyUntil = 5_000.0), Book(id = "c")))
        assertTrue(Rail.working(me, 1_000))
        assertEquals(2_000L, Rail.nextBusyEnd(me, 1_000))
        assertEquals(5_000L, Rail.nextBusyEnd(me, 2_000))
        assertFalse(Rail.working(me, 5_000))
        assertEquals(null, Rail.nextBusyEnd(me, 5_000))
    }

    @Test fun theCubeIsCurrentWithNothingOpenOrADm() {
        val me = Me(email = "dex@x", books = listOf(Book(id = "dm", dm = true), Book(id = "room")))
        assertTrue(Rail.atHome(me, null))
        assertTrue(Rail.atHome(me, "dm"))
        assertFalse(Rail.atHome(me, "room"))
    }

    @Test fun neighboursOfOneTintStandAsARunAndAFolderBreaksIt() {
        val me = Me(
            email = "dex@x",
            books = listOf(
                Book(id = "a", position = 0.0, tint = "blue"),
                Book(id = "b", position = 1.0, tint = "blue"),
                Book(id = "c", position = 2.0, tint = "blue", railFolder = "f"),
                Book(id = "d", position = 3.0, tint = "blue"),
                Book(id = "e", position = 4.0, tint = "pink"),
                Book(id = "g", position = 5.0, tint = "nope"),
            ),
            folders = listOf(Me.Folder("f", position = 2.0)),
        )
        val tiles = Rail.tiles(Rail.entries(me)).map { Triple(it.entry.id, it.joinsBefore, it.joinsAfter) to it.tint }
        assertEquals(
            listOf(
                Triple("a", false, true) to "blue",
                Triple("b", true, false) to "blue",
                Triple("f", false, false) to null,
                Triple("d", false, false) to "blue",
                Triple("e", false, false) to "pink",
                Triple("g", false, false) to null,
            ),
            tiles,
        )
    }
}
