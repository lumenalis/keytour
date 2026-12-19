package io.github.cherycontrol
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.CRC32

/** Bounded PNG-only payload; never interprets a code as a path, URL or network resource. */
object WidgetPngCode {
 const val prefix="chery-png:"
 const val maxInput=512*1024
 const val maxBytes=12*1024
 private val signature=byteArrayOf(137.toByte(),80,78,71,13,10,26,10)
 fun dimensions(data: ByteArray,maxDimension: Int): Pair<Int,Int>? {
  if(data.size<45 || data.size>maxInput || !data.copyOfRange(0,8).contentEquals(signature)) return null
  var offset=8;var width=0;var height=0;var idat=false
  while(offset+12<=data.size) {
   val length=ByteBuffer.wrap(data,offset,4).order(ByteOrder.BIG_ENDIAN).int
   if(length<0 || offset.toLong()+12+length>data.size) return null
   val type=String(data,offset+4,4,Charsets.US_ASCII)
   val crc=CRC32().apply {update(data,offset+4,length+4)}.value
   val expected=ByteBuffer.wrap(data,offset+8+length,4).int.toLong() and 0xffffffffL
   if(crc!=expected || type in setOf("acTL","fcTL","fdAT")) return null
   if(offset==8) {
    if(type!="IHDR" || length!=13) return null
    width=ByteBuffer.wrap(data,offset+8,4).int;height=ByteBuffer.wrap(data,offset+12,4).int
    if(width !in 1..maxDimension || height !in 1..maxDimension) return null
   } else if(type=="IHDR") return null
   if(type=="IDAT") idat=true
   if(type=="IEND") return if(length==0 && idat && offset+12==data.size) width to height else null
   offset+=length+12
  }
  return null
 }
 fun decode(code: String): ByteArray? {
  if(!code.startsWith(prefix) || code.length>prefix.length+((maxBytes+2)/3)*4) return null
  val bytes=try {Base64.getDecoder().decode(code.substring(prefix.length))} catch(_: Exception) {return null}
  return bytes.takeIf {it.size<=maxBytes && dimensions(it,256)!=null}
 }
 fun encode(bytes: ByteArray): String {require(bytes.size<=maxBytes && dimensions(bytes,256)!=null);return prefix+Base64.getEncoder().encodeToString(bytes)}
}
