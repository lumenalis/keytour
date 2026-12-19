package io.github.cherycontrol
import io.github.cheryvehiclesdk.*
import org.junit.Assert.*
import org.junit.Test
class SmsFailurePolicyTest {
 @Test fun rateLimitsRetainResendGuard() {for(e in listOf(ZhiyunException("service","0830"),ZhiyunException("http","429"),CheryException("business","429"),CheryException("http","429"))) assertEquals(SmsFailurePolicy.Outcome.RATE_LIMITED,SmsFailurePolicy.outcome(e))}
 @Test fun knownRejectionsAreDistinctFromUncertainDelivery() {assertEquals(SmsFailurePolicy.Outcome.REJECTED,SmsFailurePolicy.outcome(ZhiyunException("service","0843")));assertEquals(SmsFailurePolicy.Outcome.REJECTED,SmsFailurePolicy.outcome(IllegalArgumentException()));for(e in listOf(java.io.IOException(),CheryException("http","503"),ZhiyunException("http","500"))) assertEquals(SmsFailurePolicy.Outcome.UNCERTAIN,SmsFailurePolicy.outcome(e))}
}
