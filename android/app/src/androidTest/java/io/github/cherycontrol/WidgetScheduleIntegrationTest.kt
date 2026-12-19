package io.github.cherycontrol
import android.app.job.JobScheduler
import android.app.job.JobInfo
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
class WidgetScheduleIntegrationTest {
 @Test fun realWidgetBindingRegistersPersistentNetworkJobAndRestoresIt() {
  val c=InstrumentationRegistry.getInstrumentation().targetContext
  val host=AppWidgetHost(c,9381);val id=host.allocateAppWidgetId()
  try {
   assertTrue("Grant bind permission on dedicated emulator first",AppWidgetManager.getInstance(c).bindAppWidgetIdIfAllowed(id,ComponentName(c,VehicleSmallWidgetProvider::class.java)))
   WidgetRefreshSchedule.ensure(c)
   val scheduler=c.getSystemService(JobScheduler::class.java)
   val job=scheduler.getPendingJob(4102) ?: error("Job missing")
   assertTrue(job.isPersisted);assertEquals(30*60*1000L,job.intervalMillis);assertEquals(JobInfo.NETWORK_TYPE_ANY,job.networkType)
   assertEquals(ComponentName(c,WidgetRefreshJob::class.java),job.service)
   scheduler.cancel(4102)
   WidgetRefreshRestoreReceiver().onReceive(c,Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
   assertNotNull(scheduler.getPendingJob(4102))
  } finally {host.deleteAppWidgetId(id);WidgetRefreshSchedule.ensure(c)}
 }
}
