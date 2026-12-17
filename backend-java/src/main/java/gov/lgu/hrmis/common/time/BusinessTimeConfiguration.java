package gov.lgu.hrmis.common.time;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class BusinessTimeConfiguration {
    @Bean
    public Clock businessClock(@Value("${hrmis.business-zone:Asia/Manila}") String zone) {
        var configured=ZoneId.of(zone);
        if (!configured.equals(ZoneId.of("Asia/Manila"))) {
            throw new IllegalArgumentException("hrmis.business-zone (HRMIS_BUSINESS_ZONE) must be Asia/Manila; business dates must match the database posting-date invariant.");
        }
        return Clock.system(configured);
    }
}
