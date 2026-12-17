package gov.lgu.hrmis.security;

import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;

class LoginAttemptThrottleTest {
    static class Time extends Clock {Instant now=Instant.parse("2026-09-01T00:00:00Z");public Instant instant(){return now;}public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return Clock.fixed(now,z);}}
    final Time time=new Time();
    LoginAttemptThrottle throttle(int pair,int source,int capacity){return new LoginAttemptThrottle(time,pair,source,capacity,Duration.ofMinutes(1));}
    @Test void repeatedPairIsBoundedAndWindowExpires(){var t=throttle(2,10,20);assertThat(t.allow("name","source")).isTrue();assertThat(t.allow("name","source")).isTrue();assertThat(t.allow("name","source")).isFalse();time.now=time.now.plusSeconds(60);assertThat(t.allow("name","source")).isTrue();}
    @Test void rotatingNamesCannotBypassSourceBudget(){var t=throttle(2,3,20);for(int i=0;i<3;i++)assertThat(t.allow("name"+i,"source")).isTrue();assertThat(t.allow("new","source")).isFalse();assertThat(t.allow("new","independent")).isTrue();}
    @Test void successClearsOnlyItsPairAndRetainsSourceBudget(){var t=throttle(1,3,20);t.allow("one","source");t.allow("two","source");t.succeeded("one","source");assertThat(t.allow("two","source")).isFalse();assertThat(t.allow("one","source")).isTrue();t.succeeded("one","source");assertThat(t.allow("one","source")).isFalse();}
    @Test void resetClearsOnlyTargetIdentityAcrossSources(){var t=throttle(1,10,20);t.allow("one","a");t.allow("one","b");t.allow("two","a");t.credentialsChanged(new LoginAttemptThrottle.CredentialsChanged("one"));assertThat(t.allow("one","a")).isTrue();assertThat(t.allow("one","b")).isTrue();assertThat(t.allow("two","a")).isFalse();}
    @Test void capacityIsBoundedWithoutEvictingActiveAbuseWindows(){var t=throttle(1,5,2);assertThat(t.allow("one","a")).isTrue();assertThat(t.allow("flood","b")).isFalse();assertThat(t.allow("one","a")).isFalse();time.now=time.now.plusSeconds(60);assertThat(t.allow("flood","b")).isTrue();}
    @Test void processRestartDropsEphemeralCounters(){var first=throttle(1,5,20);first.allow("one","a");assertThat(first.allow("one","a")).isFalse();assertThat(throttle(1,5,20).allow("one","a")).isTrue();}
    @Test void forwardedHeadersDoNotChangeThrottleSourceAndResponsesAreGeneric()throws Exception{
        var filter=new LoginThrottleFilter(throttle(1,10,20));
        for(String identity:new String[]{"existing","nonexistent"}){
            var first=new MockHttpServletRequest("POST","/login");first.setParameter("username",identity);first.setRemoteAddr("127.0.0.1");
            filter.doFilter(first,new MockHttpServletResponse(),(r,s)->{});
            var second=new MockHttpServletRequest("POST","/login");second.setParameter("username",identity);second.setRemoteAddr("127.0.0.1");second.addHeader("X-Forwarded-For","203.0.113.99");second.addHeader("Forwarded","for=203.0.113.98");
            var response=new MockHttpServletResponse();filter.doFilter(second,response,(r,s)->fail("Throttled request reached authentication"));
            assertThat(response.getStatus()).isEqualTo(302);assertThat(response.getRedirectedUrl()).isEqualTo("/login?error");assertThat(response.getContentAsString()).isEmpty();
        }
    }
}
