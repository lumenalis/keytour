package io.github.cherycontrol

/** In-memory transaction. No car state or layout is persisted until the caller applies it. */
class HomeTagDraft(initial: List<HomeTag>) {
 var tags=initial.toList();private set
 var selected: String?=initial.lastOrNull()?.id
 private val past=mutableListOf<List<HomeTag>>()
 private val future=mutableListOf<List<HomeTag>>()
 val canUndo get()=past.isNotEmpty()
 val canRedo get()=future.isNotEmpty()
 val current get()=tags.firstOrNull {it.id==selected}
 fun checkpoint() {if(past.lastOrNull()!=tags) {past.add(tags.toList());if(past.size>40)past.removeAt(0)};future.clear()}
 fun set(next: List<HomeTag>,record: Boolean=true) {require(next.size<=12 && next.map {it.id}.distinct().size==next.size);next.forEach {it.validate()};if(next==tags)return;if(record)checkpoint();tags=next.toList();if(tags.none {it.id==selected})selected=tags.lastOrNull()?.id}
 fun replace(tag: HomeTag,record: Boolean=true)=set(tags.map {if(it.id==tag.id)tag else it},record)
 fun undo() {if(past.isEmpty())return;future.add(tags);tags=past.removeAt(past.lastIndex);if(tags.none {it.id==selected})selected=tags.lastOrNull()?.id}
 fun redo() {if(future.isEmpty())return;past.add(tags);tags=future.removeAt(future.lastIndex);if(tags.none {it.id==selected})selected=tags.lastOrNull()?.id}
}
