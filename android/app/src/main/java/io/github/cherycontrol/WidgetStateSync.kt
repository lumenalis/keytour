package io.github.cherycontrol

import org.json.JSONObject
import java.util.UUID

/** Sibling widgets keep their binding and settings; old confirmation capabilities are revoked. */
object WidgetStateSync {
 fun sibling(current: WidgetRecord,source: WidgetRecord): WidgetRecord? {
  if(current.id==source.id || current.provider!=source.provider || current.account!=source.account || current.vin!=source.vin || source.running) return null
  return current.copy(running=false,snapshot=JSONObject(source.snapshot.toString()),status=source.status,feedback=source.feedback,
   armed="",expires=0,token=UUID.randomUUID().toString())
 }
}
