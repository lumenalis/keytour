package io.github.cherycontrol
import org.junit.Assert.*
import org.junit.Test
class HomeTagTest {
 @Test fun persistTagsAndOldLayouts() {val tag=HomeTag(source="raw:oilSurplus",x=1.0,y=0.0,alpha=60,locked=true,condition="raw:airState",expected="0");val b=HomeBlock(kind="sticker",tags=listOf(tag));assertEquals(b,HomeBlock.decode(HomeBlock.encode(listOf(b))).single());assertTrue(HomeBlock.decode(HomeBlock.encode(listOf(HomeBlock(kind="fuel")))).single().tags.isEmpty());assertEquals(tag,HomeTag.parse(tag.json()))}
 @Test fun visibilityAndBounds() {val t=HomeTag(condition="raw:airState",expected="0");assertTrue(t.visible {"0"});assertFalse(t.visible {"未上报"});assertTrue(HomeTag().visible {""});for(bad in listOf(t.copy(x=Double.NaN),t.copy(y=1.1),t.copy(size=0),t.copy(alpha=101),t.copy(source="bad/path")))assertThrows(IllegalArgumentException::class.java) {bad.validate()};assertThrows(IllegalArgumentException::class.java) {HomeBlock(kind="sticker",tags=List(13){HomeTag()}).validate()}}
}
