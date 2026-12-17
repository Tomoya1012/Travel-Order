package gov.lgu.hrmis.operations;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.*;

class ProductionEnvironmentTest {
    MockEnvironment environment(String profile)throws Exception{
        var e=new MockEnvironment();e.setActiveProfiles(profile);
        var loader=new YamlPropertySourceLoader();
        for(String resource:List.of("application.yml","application-"+profile+".yml"))
            for(var source:loader.load(resource,new ClassPathResource(resource)))e.getPropertySources().addFirst(source);
        e.getPropertySources().addFirst(new MapPropertySource("external-test-settings",new HashMap<>(Map.of(
            "DB_URL","jdbc:postgresql://database.invalid/hrmis","HRMIS_DB_SCHEMA","hrmis",
            profile.equals("prod")?"DB_USERNAME":"MIGRATION_DB_USERNAME","fictional_role",
            profile.equals("prod")?"DB_PASSWORD":"MIGRATION_DB_PASSWORD","fictional-test-secret"))));
        return e;
    }
    @ParameterizedTest @ValueSource(strings={"prod","prod-release"})
    void acceptsDedicatedExternalConfiguration(String profile)throws Exception{ProductionEnvironment.validate(environment(profile));}
    @ParameterizedTest @ValueSource(strings={"DB_URL","DB_USERNAME","DB_PASSWORD","HRMIS_DB_SCHEMA"})
    void missingCriticalSettingFailsWithoutSecretDisclosure(String key)throws Exception{
        var e=environment("prod");((MapPropertySource)e.getPropertySources().get("external-test-settings")).getSource().put(key,"");
        assertThatThrownBy(()->ProductionEnvironment.validate(e)).isInstanceOf(IllegalStateException.class).hasMessageNotContaining("fictional-test-secret");
    }
    @ParameterizedTest @ValueSource(strings={"debug","trace","spring.flyway.clean-disabled","server.servlet.session.cookie.secure","server.forward-headers-strategy","spring.jpa.hibernate.ddl-auto","hrmis.business-zone","management.endpoints.web.exposure.include","logging.level.org.apache.pdfbox","server.address"})
    void rejectsUnsafeOverrides(String key)throws Exception{
        var e=environment("prod");e.getPropertySources().addFirst(new MapPropertySource("override",Map.of(key,"unsafe")));
        assertThatThrownBy(()->ProductionEnvironment.validate(e)).isInstanceOf(IllegalStateException.class).hasMessageNotContaining("fictional-test-secret");
    }
    @ParameterizedTest @ValueSource(strings={"test","bootstrap-admin","emergency-recovery","prod-release"})
    void rejectsMixedProfiles(String other)throws Exception{var e=environment("prod");e.setActiveProfiles("prod",other);assertThatThrownBy(()->ProductionEnvironment.validate(e)).isInstanceOf(IllegalStateException.class);}
    @ParameterizedTest @ValueSource(strings={"HRMIS_BOOTSTRAP_PASSWORD","HRMIS_EMERGENCY_SECRET_SHA256","MIGRATION_DB_PASSWORD"})
    void rejectsLingeringMaintenanceSecrets(String key)throws Exception{var e=environment("prod");e.getPropertySources().addFirst(new MapPropertySource("maintenance",Map.of(key,"fictional-sensitive-value")));assertThatThrownBy(()->ProductionEnvironment.validate(e)).isInstanceOf(IllegalStateException.class).hasMessageNotContaining("fictional-sensitive-value");}
    @Test void existingNonProductionProfilesAreUnaffected(){var e=new MockEnvironment();e.setActiveProfiles("test");ProductionEnvironment.validate(e);}
}
