package io.github.cherycontrol

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class VehicleExecutionTest {
 @Test fun completedPreflightCanScheduleOneCommandWithoutSelfBusyRace() {
  val done=CountDownLatch(1);val result=mutableListOf<Boolean>()
  VehicleExecution.execute({result.add(VehicleExecution.isBusy)},{
   result.add(VehicleExecution.isBusy)
   VehicleExecution.execute({result.add(VehicleExecution.isBusy)},{result.add(VehicleExecution.isBusy);done.countDown()})
  })
  assertTrue(done.await(3,TimeUnit.SECONDS));assertEquals(listOf(true,false,true,false),result)
 }
}
