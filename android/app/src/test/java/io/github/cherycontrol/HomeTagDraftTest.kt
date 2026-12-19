package io.github.cherycontrol
import org.junit.Assert.*
import org.junit.Test
class HomeTagDraftTest {
 @Test fun transactionalUndoRedo() {val a=HomeTag(source="fuel");val initial=listOf(a);val d=HomeTagDraft(initial);d.replace(a.copy(size=30));assertEquals(16,initial[0].size);assertTrue(d.canUndo);d.undo();assertEquals(initial,d.tags);assertTrue(d.canRedo);d.redo();assertEquals(30,d.current!!.size);d.undo();d.replace(a.copy(prefix="油量 "));assertFalse(d.canRedo)}
 @Test fun sliderIsOneUndoAndSelectionRecovers() {val a=HomeTag();val d=HomeTagDraft(listOf(a));d.checkpoint();d.replace(a.copy(size=20),false);d.replace(a.copy(size=24),false);d.undo();assertEquals(16,d.current!!.size);d.set(emptyList());assertNull(d.current);d.undo();assertNotNull(d.current);assertThrows(IllegalArgumentException::class.java) {d.set(List(13){HomeTag()})}}
}
