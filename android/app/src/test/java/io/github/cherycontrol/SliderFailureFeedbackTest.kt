package io.github.cherycontrol
import org.junit.Test
import org.junit.Assert.*
class SliderFailureFeedbackTest {
 @Test fun sourceFailureIsNotReportedAsUserCancellation() {val e=IllegalArgumentException("Slider source mismatch");assertFalse(SliderFailureFeedback.cancelled(e));assertTrue(SliderFailureFeedback.message(e).contains("来源校验失败"))}
 @Test fun onlyExplicitCancellationIsCancellation() {assertTrue(SliderFailureFeedback.cancelled(IllegalStateException("Slider cancelled")));assertFalse(SliderFailureFeedback.cancelled(IllegalStateException("Slider expired")))}
 @Test fun untrustedDetailsAreNeverShown() {assertFalse(SliderFailureFeedback.message(IllegalArgumentException("private-ticket-fixture")).contains("private-ticket-fixture"))}
}
