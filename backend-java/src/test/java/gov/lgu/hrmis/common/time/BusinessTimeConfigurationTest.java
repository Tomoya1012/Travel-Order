package gov.lgu.hrmis.common.time;

import java.time.*;
import java.util.TimeZone;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class BusinessTimeConfigurationTest {
    @Test void manilaDateAdvancesWhileUtcIsStillPreviousDay() {
        var zone=new BusinessTimeConfiguration().businessClock("Asia/Manila").getZone();
        var instant=Instant.parse("2026-06-30T16:30:00Z");
        assertThat(LocalDate.now(Clock.fixed(instant,zone))).isEqualTo(LocalDate.of(2026,7,1));
        assertThat(LocalDate.now(Clock.fixed(instant,ZoneOffset.UTC))).isEqualTo(LocalDate.of(2026,6,30));
    }
    @Test void businessZoneIsIndependentOfJvmDefaultAndRestrictedToManila() {
        var previous=TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Honolulu"));
            assertThat(new BusinessTimeConfiguration().businessClock("Asia/Manila").getZone()).isEqualTo(ZoneId.of("Asia/Manila"));
            assertThatThrownBy(()->new BusinessTimeConfiguration().businessClock("UTC"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("must be Asia/Manila");
        } finally { TimeZone.setDefault(previous); }
    }
    @Test void invalidBusinessZoneFailsFast() {
        assertThatThrownBy(()->new BusinessTimeConfiguration().businessClock("invalid-zone")).isInstanceOf(DateTimeException.class);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"UTC","America/New_York","Asia/Singapore"})
    void incompatibleBusinessZonePreventsContextStartup(String zone) {
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
            .withUserConfiguration(BusinessTimeConfiguration.class)
            .withPropertyValues("hrmis.business-zone="+zone)
            .run(context->assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasStackTraceContaining("HRMIS_BUSINESS_ZONE").hasStackTraceContaining("must be Asia/Manila"));
    }
    @Test void manilaConfigurationStartsWithAnInstantBasedClock() {
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
            .withUserConfiguration(BusinessTimeConfiguration.class)
            .withPropertyValues("hrmis.business-zone=Asia/Manila")
            .run(context->{
                assertThat(context).hasNotFailed();
                var clock=context.getBean(Clock.class);
                assertThat(clock.getZone()).isEqualTo(ZoneId.of("Asia/Manila"));
                assertThat(clock.instant()).isBetween(Instant.now().minusSeconds(5),Instant.now().plusSeconds(5));
            });
    }
}
