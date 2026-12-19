package io.github.cherycontrol
import org.junit.Assert.*
import org.junit.Test
class SeatComfortTest {
 @Test fun singleSeatNoCoupledDefaults() {for(s in SeatComfortView.seats.keys) for(h in listOf(true,false)) {val c=SeatComfortView.control(s,h,"2");assertEquals("seat",c.action);assertEquals(1,c.parameters.length());assertEquals("2",c.parameters.getString(s+if(h) "Heating" else "Airy"));ConfiguredControl.validate(c,"0")}}
 @Test fun rejectUnknownSeatAndUnconfirmedInput() {for(v in listOf("","-1","1.5","1000","abc")) assertThrows(IllegalArgumentException::class.java) {SeatComfortView.control("mSeat",true,v)};assertThrows(IllegalArgumentException::class.java) {SeatComfortView.control("unknown",true,"1")}}
}
